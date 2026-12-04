(function runResumeCases(source) {
  const passed=[];
  function check(value,message) { if (!value) throw Error(message); }
  function test(name,run) { run(); passed.push(name); }
  function fixture(options={}) {
    const values=new Map(Object.entries(options.values||{})), session=new Map(Object.entries(options.session||{}));
    const writes=[], messages=[], listeners=[];
    function store(map) { return {get length(){return map.size;},key:i=>Array.from(map.keys())[i],getItem:k=>map.has(k)?map.get(k):null,
      setItem:(k,v)=>{writes.push(k);map.set(k,String(v));},removeItem:k=>{writes.push(k);map.delete(k);}}; }
    const location=new URL(options.url||'https://any-player.test/watch/episode');
    const video={localName:'video',readyState:4,ended:false,paused:false,currentTime:70,currentSrc:'https://cdn.test/video.mp4',
      getAttribute:()=>null};
    const attrs=data=>({getAttribute:key=>data[key]||null});
    const nodes=options.top?{'#watch-main':attrs({'data-id':'160'}),'#w-episodes a.active':attrs({'data-id':'3055'}),
      '#player iframe':{src:'https://another-player.test/stream/s-2/72668/sub'}}:{};
    const doc={querySelector:s=>s==='#megaplay-player video' && options.player?video:nodes[s]||null,
      querySelectorAll:s=>s==='*'?(options.top?[]:options.multiple?[video,{...video}]:[video]):options.top?[attrs({'data-ep-id':options.wrongEpisode?'999':'3055'})]:[]};
    const win={addEventListener:(...args)=>listeners.push(args),slimResumeRecovery:{postMessage:s=>messages.push(JSON.parse(s))}};
    win.top=options.top?win:{};win.parent={};
    const make=new Function('window','document','location','localStorage','sessionStorage','realId','frames','return ('+source+');');
    const api=make(win,doc,location,store(values),store(session),options.realId||'72668',[]);
    return {values,session,writes,messages,listeners,video,doc,location,api,run:()=>api(null),inspect:()=>api(null).inspect()};
  }
  const record=JSON.stringify({url:'https://cdn.test/video.mp4',currentTime:70,quality:'keep'});
  test('inspection is read-only and not host restricted',()=>{
    const f=fixture({values:{progress:record}}),r=f.inspect();check(r.supported && r.ops.length===1,'generic exact source not detected');check(f.writes.length===0,'inspection wrote storage');
  });
  test('JSON reset preserves preferences and other videos',()=>{
    const f=fixture({values:{progress:record,other:'{"url":"https://cdn.test/other.mp4","currentTime":22}',login:'keep'}});
    f.run().apply(f.inspect());check(JSON.parse(f.values.get('progress')).currentTime===0,'not reset');check(JSON.parse(f.values.get('progress')).quality==='keep','preference lost');check(f.values.get('login')==='keep' && f.writes.length===1,'unrelated data changed');
  });
  test('full-source numeric keys remove only this video',()=>{
    const key='resume:https://cdn.test/video.mp4';const f=fixture({values:{[key]:'70','resume:https://cdn.test/other.mp4':'99','resume':'60'}});
    f.run().apply(f.inspect());check(!f.values.has(key) && f.writes.length===1,'numeric key scope');
  });
  test('session storage has separate scoped support',()=>{
    const f=fixture({session:{progress:record}});f.run().apply(f.inspect());check(JSON.parse(f.session.get('progress')).currentTime===0 && f.values.size===0,'wrong store');
  });
  test('time-like keys without a video identity are unsupported',()=>{
    const f=fixture({values:{time:'70',resume:'70',progress:'{"currentTime":70}'}});const r=f.inspect();check(!r.supported && r.ops.length===0,'guessed ambiguous keys');
  });
  test('known player recipe works without an origin allowlist',()=>{
    const f=fixture({player:true,url:'https://another-player.test/stream/s-2/72668/sub',values:{vc_72668_time:'70',vc_999_time:'80','jwplayer.volume':'0.4'}});
    f.run().apply(f.inspect());check(!f.values.has('vc_72668_time') && f.values.get('vc_999_time')==='80' && f.writes.length===1,'player key scope');
  });
  test('player URL and real media ID must agree',()=>{
    const f=fixture({player:true,realId:'999',url:'https://another-player.test/stream/s-2/72668/sub',values:{vc_72668_time:'70'}});check(!f.inspect().supported,'mismatch accepted');
  });
  test('companion reset preserves other episodes and metadata',()=>{
    const f=fixture({top:true,values:{'playing.160':'{"id":3055,"position":70,"custom":"keep"}','user.playing':'{"160":[3055,"70"],"999":[123,"90"]}'}});
    const r=f.inspect();check(r.link==='https://another-player.test/stream/s-2/72668/sub','missing pairing');f.run().apply(r);
    check(JSON.parse(f.values.get('playing.160')).position===0 && JSON.parse(f.values.get('playing.160')).custom==='keep','metadata lost');
    check(!JSON.parse(f.values.get('user.playing'))['160'] && JSON.parse(f.values.get('user.playing'))['999'][1]==='90','other episode lost');
  });
  test('different episode for the same show is preserved',()=>{
    const f=fixture({top:true,values:{'playing.160':'{"id":999,"position":70}','user.playing':'{"160":[999,"70"]}'}});check(f.inspect().ops.length===0,'different episode selected');
  });
  test('mismatched server prevents companion pairing',()=>{
    const f=fixture({top:true,wrongEpisode:true,values:{'playing.160':'{"id":3055,"position":70}'}});check(!f.inspect().link,'wrong server paired');
  });
  test('malformed companion storage fails before writes',()=>{
    const f=fixture({top:true,values:{'playing.160':'{"id":3055,"position":70}','user.playing':'broken'}});let failed=false;try{f.inspect();}catch(_){failed=true;}check(failed && !f.writes.length,'malformed map accepted');
  });
  test('changed stored video identity refuses the whole document',()=>{
    const f=fixture({values:{progress:record}}),r=f.inspect();f.values.set('progress','{"url":"https://cdn.test/other.mp4","currentTime":10}');let failed=false;
    try{f.run().apply(r);}catch(_){failed=true;}check(failed && !f.writes.length,'changed source modified');
  });
  test('all operations preflight before mutation',()=>{
    const f=fixture({values:{a:record,b:record}}),r=f.inspect();f.values.set('b','broken');try{f.run().apply(r);}catch(_){}check(!f.writes.length,'partial preflight mutation');
  });
  test('zero resume is supported but has no pending operations',()=>{
    const f=fixture({values:{progress:'{"url":"https://cdn.test/video.mp4","currentTime":0}'}}),r=f.inspect();check(r.supported && !r.ops.length,'zero treated as positive');
  });
  test('large storage collections are skipped',()=>{
    const values={progress:record};for(let i=0;i<256;i++)values['k'+i]='keep';check(!fixture({values}).inspect().ops.length,'unbounded scan');
  });
  test('large individual records are skipped',()=>{
    const f=fixture({values:{progress:JSON.stringify({url:'https://cdn.test/video.mp4',position:4,huge:'x'.repeat(17000)})}});check(!f.inspect().ops.length,'oversized record scanned');
  });
  test('multiple playing videos refuse inspection',()=>{
    const f=fixture({multiple:true});let failed=false;try{f.inspect();}catch(_){failed=true;}check(failed,'ambiguous video accepted');
  });
  test('ordinary inspection and reset do not accumulate listeners',()=>{
    const f=fixture({values:{progress:record}});f.inspect();f.inspect();f.run().apply(f.inspect());check(!f.listeners.length,'extra listeners installed');f.api(null,true);check(f.listeners.length===1,'base listener missing');
  });
  test('document-start plan refuses a different URL or origin',()=>{
    const f=fixture({values:{progress:record}}),r=f.inspect();f.api({nonce:'test',documents:[{...r,href:'https://other.test/watch/episode'}]});check(!f.writes.length,'wrong URL reset');
    f.api({nonce:'test',documents:[{...r,origin:'https://other.test'}]});check(!f.writes.length,'wrong origin reset');
  });
  test('document-start acknowledgement follows successful writes',()=>{
    const f=fixture({values:{progress:record}}),r=f.inspect();f.api({nonce:'test',documents:[r]});check(f.messages[0].op==='applied' && f.messages[0].count===1,'missing acknowledgement');
  });
  test('boolean and whitespace positions are not numeric progress',()=>{
    for(const position of [true,false,' ']){const f=fixture({values:{progress:JSON.stringify({url:'https://cdn.test/video.mp4',position})}});check(!f.inspect().supported,'non-number accepted');}
  });
  return passed;
})
