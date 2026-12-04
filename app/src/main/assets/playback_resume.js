(function ResumeRecovery(plan, listen) {
  'use strict';
  const own = (o,k) => Object.prototype.hasOwnProperty.call(o,k);
  const object = o => o && typeof o === 'object' && !Array.isArray(o);
  const id = v => /^[1-9][0-9]{0,11}$/.test(String(v || '')) ? String(v) : null;
  const number = v => (typeof v === 'number' || (typeof v === 'string' && v.trim() !== '')) && Number.isFinite(Number(v)) && Number(v) >= 0 ? Number(v) : null;
  const send = data => { try { window.slimResumeRecovery.postMessage(JSON.stringify(data)); } catch (_) {} };
  const storage = name => name === 'local' ? localStorage : sessionStorage;
  function inspect() {
    const report = {href:location.href, origin:location.origin, ops:[], supported:false};
    const videos=[];
    function collect(root) {
      for (const element of root.querySelectorAll('*')) {
        if (element.localName === 'video' && element.readyState >= 1 && !element.ended) videos.push(element);
        if (element.shadowRoot) collect(element.shadowRoot);
      }
    }
    collect(document);
    const playing=videos.filter(v=>!v.paused);
    if (playing.length>1) throw Error('Multiple playing videos');
    const video=playing[0] || videos.find(v=>v.currentTime>0) || videos[0];
    if (video) {
      const sources=[video.currentSrc,video.getAttribute('src')].filter(Boolean).map(s=>new URL(s,location.href).href);
      report.video={playing:!video.paused,identity:sources.join('|'),position:video.currentTime};
      // A full source URL provides an exact identity, unlike title/time-like key guesses.
      let budget=131072;
      for (const name of ['local','session']) {
        const store=storage(name);
        if (store.length>256) continue;
        for (let i=0;i<store.length;i++) {
          const key=store.key(i);
          if (!key || key.length>2048) continue;
          const raw=store.getItem(key);
          if (!raw || raw.length>16384 || (budget-=raw.length)<0) continue;
          const match=/^(?:resume|position|currentTime)[:_](https?:\/\/.+)$/.exec(key);
          if (match && sources.includes(match[1]) && number(raw)!==null) {
            report.supported=true;
            if (number(raw)>0) report.ops.push({storage:name,key,kind:'number'});
          }
          let data; try { data=JSON.parse(raw); } catch (_) { continue; }
          if (!object(data)) continue;
          const sourceField=['src','url','videoUrl'].find(f=>typeof data[f]==='string' && sources.includes(data[f]));
          const field=['currentTime','position'].find(f=>own(data,f) && number(data[f])!==null);
          if (!sourceField || !field) continue;
          report.supported=true;
          if (number(data[field])>0) report.ops.push({storage:name,key,kind:'json',sourceField,source:data[sourceField],field});
        }
      }
      // Megaplay-style resume: require agreement between the live player's ID and URL.
      const match=/^\/stream\/s-[0-9]+\/([1-9][0-9]{0,11})\/[a-z0-9-]+\/?$/.exec(location.pathname);
      const real=typeof realId==='undefined'?null:id(realId);
      if (match && match[1]===real && document.querySelector('#megaplay-player video')===video) {
        report.video.identity+='|vc:'+real;
        report.supported=true;
        const key='vc_'+real+'_time', value=number(localStorage.getItem(key));
        if (value>0) report.ops.push({storage:'local',key,kind:'number'});
      }
    }
    // Companion page records: identified structurally and paired with the selected frame.
    if (window===window.top) {
      const show=id(document.querySelector('#watch-main')?.getAttribute('data-id'));
      const episode=id(document.querySelector('#w-episodes a.active')?.getAttribute('data-id'));
      const servers=Array.from(document.querySelectorAll('#w-servers .servers .type li.active[data-ep-id]'));
      const frame=document.querySelector('#player iframe');
      if (show && episode && frame && servers.length && servers.every(s=>id(s.getAttribute('data-ep-id'))===episode)) {
        const frameUrl=new URL(frame.src,location.href);
        if (/^\/stream\/s-[0-9]+\/[1-9][0-9]{0,11}\/[a-z0-9-]+\/?$/.test(frameUrl.pathname)) {
          report.link=frameUrl.href;
          const key='playing.'+show, raw=localStorage.getItem(key), mapRaw=localStorage.getItem('user.playing');
          if ((raw && raw.length>16384) || (mapRaw && mapRaw.length>131072)) throw Error('Progress record exceeds inspection limit');
          const data=raw===null?null:JSON.parse(raw), map=mapRaw===null?null:JSON.parse(mapRaw);
          if ((data!==null && !object(data)) || (map!==null && !object(map))) throw Error('Unrecognized page progress');
          if (data && id(data.id)===episode && number(data.position)>0) report.ops.push({storage:'local',key,kind:'episode',episode});
          if (map && own(map,show) && Array.isArray(map[show]) && id(map[show][0])===episode && number(map[show][1])>0)
            report.ops.push({storage:'local',key:'user.playing',kind:'map',show,episode});
        }
      }
    }
    if (report.ops.length>32) throw Error('Too many resume records');
    return report;
  }
  function apply(documentPlan) {
    // Preflight the whole document before mutating anything; preserve unrelated fields.
    const writes=[];
    for (const op of documentPlan.ops) {
      const store=storage(op.storage), raw=store.getItem(op.key);
      if (raw===null) continue;
      let value;
      if (op.kind==='number') {
        if (number(raw)===null) throw Error('Resume format changed');
        value=null;
      } else {
        const data=JSON.parse(raw);
        if (!object(data)) throw Error('Resume format changed');
        if (op.kind==='json') {
          if (data[op.sourceField]!==op.source || number(data[op.field])===null) throw Error('Video identity changed');
          data[op.field]=0;
        } else if (op.kind==='episode') {
          if (id(data.id)!==op.episode) throw Error('Episode changed');
          data.position=0;
        } else if (op.kind==='map') {
          if (!own(data,op.show)) continue;
          if (!Array.isArray(data[op.show]) || id(data[op.show][0])!==op.episode) throw Error('Episode changed');
          delete data[op.show];
        } else throw Error('Unknown resume operation');
        value=op.kind==='map' && !Object.keys(data).length?null:JSON.stringify(data);
      }
      writes.push({store,key:op.key,value});
    }
    for (const write of writes) {
      if (write.value===null) write.store.removeItem(write.key);
      else write.store.setItem(write.key,write.value);
    }
    return writes.length;
  }
  if (plan) {
    for (const entry of plan.documents) {
      if (location.href===entry.href && location.origin===entry.origin) {
        try { send({op:'applied',nonce:plan.nonce,href:entry.href,count:apply(entry)}); }
        catch (_) { send({op:'failed',nonce:plan.nonce,href:entry.href}); }
      }
    }
  }
  function request(nonce) {
    for (let i=0;i<frames.length;i++) frames[i].postMessage('slim-resume:'+nonce,'*');
    try { send({op:'inspection',nonce,report:inspect()}); }
    catch (_) { send({op:'inspection',nonce,report:{href:location.href,origin:location.origin,invalid:true,ops:[]}}); }
  }
  if (listen) window.addEventListener('message',event=>{
    if (event.source!==window.parent || typeof event.data!=='string' || !/^slim-resume:[0-9a-f-]{36}$/.test(event.data)) return;
    request(event.data.slice(12));
  });
  return {inspect,apply,request};
})
