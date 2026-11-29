(function(token) {
  'use strict';
  const doc = document, origin = location.origin;
  const savedHider=window.__slimSavedElementHides;
  let selected = null, journal = [], closed = false, trail=[], revealed=false;
  const parentOf=e=>e && (e.parentElement || e.getRootNode().host);
  const safe = v => String(v || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64);
  const protectedNode = e => !e || ['HTML','BODY','HEAD','SCRIPT','STYLE','META','LINK'].includes(e.tagName);
  function hideCandidate(e) {
    const path=[],name=/^[a-zA-Z_][a-zA-Z0-9_-]{0,63}$/;
    for(let depth=0;e&&depth<4;depth++) {
      if(protectedNode(e)||e.tagName==='MAIN')return null;
      const root=e.getRootNode(),tag=e.tagName.toLowerCase();
      if(!/^[a-z][a-z0-9-]{0,31}$/.test(tag))return null;
      const candidates=[];
      if(name.test(e.id))candidates.push(tag+'#'+e.id);
      const classes=Array.from(e.classList).filter(c=>name.test(c)).slice(0,4);
      for(let n=1;n<=classes.length;n++)candidates.push(tag+'.'+classes.slice(0,n).join('.'));
      if(tag.includes('-'))candidates.push(tag);
      const selector=candidates.find(c=>c.length<=256&&root.querySelectorAll(c).length===1&&root.querySelector(c)===e);
      if(!selector)return null;
      path.unshift(selector);
      if(path.join('').length>512)return null;
      if(root===doc)return path;
      if(!(root instanceof ShadowRoot)||root.mode!=='open')return null;
      e=root.host;
    }
    return null;
  }
  function structure(e) {
    const s = getComputedStyle(e), r = e.getBoundingClientRect();
    return {tag: e.tagName.toLowerCase(), id: safe(e.id), classes: Array.from(e.classList).slice(0,12).map(safe),
      rect: {x: Math.round(r.left), y: Math.round(r.top), width: Math.round(r.width), height: Math.round(r.height)},
      style: {display:s.display, visibility:s.visibility, position:s.position, zIndex:s.zIndex,
        pointerEvents:s.pointerEvents, overflowX:s.overflowX, overflowY:s.overflowY, touchAction:s.touchAction},
      inert:e.hasAttribute('inert'), iframe:e.tagName === 'IFRAME', nativeDialog:e.tagName === 'DIALOG',
      openShadow:!!e.shadowRoot};
  }
  function report(message) {
    const connected = selected && selected.isConnected;
    const roots = [doc.documentElement,doc.body].filter(Boolean).map(structure);
    const ancestors = [];
    if(connected) {
      let p=selected.parentElement || selected.getRootNode().host;
      while(p && ancestors.length<6) { ancestors.push({tag:p.tagName.toLowerCase(),id:safe(p.id),classes:Array.from(p.classList).slice(0,8).map(safe)}); p=p.parentElement || p.getRootNode().host; }
    }
    const v=window.visualViewport;
    const w=v ? v.width : innerWidth, h=v ? v.height : innerHeight;
    let bounds=null;
    if(connected) { const r=selected.getBoundingClientRect(); bounds={left:r.left/w,top:r.top/h,right:r.right/w,bottom:r.bottom/h}; }
    return {ok:true,message,selected:connected ? structure(selected) : null,ancestors,roots,bounds,hideCandidate:connected ? hideCandidate(selected) : null,
      canParent:!!(connected&&parentOf(selected)&&trail.length<64),canPrevious:trail.some(e=>e.isConnected),savedRevealed:revealed,hasSavedActions:!!savedHider,
      edits:journal.length, protected:!connected || protectedNode(selected),
      limits:'Top document and accessible open shadow roots only. Frame contents, closed shadow roots, touch listeners and native modal state are not inspected or repaired.'};
  }
  function setStyle(e, property, value) {
    let entry=journal.find(j=>j.e===e && j.kind==='style' && j.property===property);
    if(!entry) {
      if(journal.length>=32) return;
      entry={e,kind:'style',property,previous:e.style.getPropertyValue(property),priority:e.style.getPropertyPriority(property),hadStyle:e.hasAttribute('style')};
      journal.push(entry);
    }
    e.style.setProperty(property,value,'important'); entry.applied=value;
  }
  function removeInert(e) {
    if(!e.hasAttribute('inert') || journal.some(j=>j.e===e && j.kind==='inert') || journal.length>=32) return;
    journal.push({e,kind:'inert',previous:e.getAttribute('inert')}); e.removeAttribute('inert');
  }
  function undo() {
    let conflicts=0;
    for(const j of journal.slice().reverse()) {
      if(!j.e.isConnected) { conflicts++; continue; }
      if(j.kind==='inert') {
        if(j.e.hasAttribute('inert')) { conflicts++; continue; }
        j.e.setAttribute('inert',j.previous);
      } else {
        if(j.e.style.getPropertyValue(j.property)!==j.applied || j.e.style.getPropertyPriority(j.property)!=='important') { conflicts++; continue; }
        if(j.previous) j.e.style.setProperty(j.property,j.previous,j.priority); else j.e.style.removeProperty(j.property);
      }
    }
    for(const j of journal) if(j.kind==='style' && !j.hadStyle && j.e.isConnected && j.e.style.length===0) j.e.removeAttribute('style');
    journal=[];
    return conflicts;
  }
  const api={run(supplied,action,args) {
    if(closed || supplied!==token || document!==doc || location.origin!==origin) return {ok:false,message:'Inspection session expired.'};
    switch(action) {
      case 'pick': {
        trail=[];
        const v=window.visualViewport;
        const x=Math.max(0,Math.min(.999,args.x))*(v ? v.width : innerWidth);
        const y=Math.max(0,Math.min(.999,args.y))*(v ? v.height : innerHeight);
        selected=doc.elementFromPoint(x,y);
        for(let i=0;selected && selected.shadowRoot && typeof selected.shadowRoot.elementFromPoint==='function' && i<8;i++) {
          const inner=selected.shadowRoot.elementFromPoint(x,y); if(!inner || inner===selected)break; selected=inner;
        }
        return report(selected ? 'Element selected.' : 'No element at this position.');
      }
      case 'parent':
        if(selected && selected.isConnected && parentOf(selected) && trail.length<64){trail.push(selected);selected=parentOf(selected);}
        return report('Containing element selected.');
      case 'previous':
        while(trail.length){const prior=trail.pop();if(prior.isConnected){selected=prior;break;}}
        return report('Previous selection restored.');
      case 'reveal':
        if(savedHider){revealed=!revealed;if(revealed)savedHider.pause?.();else savedHider.resume?.();}
        return report(revealed ? 'Saved actions paused; saved elements are revealed. Close or Hide saved resumes them.' : 'Saved actions active; previously hidden elements stay hidden.');
      case 'hide':
        if(!selected || !selected.isConnected) return report('Selection disappeared. Pick again.');
        if(protectedNode(selected)) return report('This document-level element cannot be hidden.');
        setStyle(selected,'display','none');
        return report(selected.tagName==='DIALOG' ? 'Hidden temporarily. Native modal state may still lock the page; it was not closed.' : 'Hidden temporarily. Page locks may remain.');
      case 'repair': {
        const before=journal.length;
        for(const root of [doc.documentElement,doc.body].filter(Boolean)) {
          const s=getComputedStyle(root);
          const changes=[];
          if(['hidden','clip'].includes(s.overflowX)) changes.push(['overflow-x','auto']);
          if(['hidden','clip'].includes(s.overflowY)) changes.push(['overflow-y','auto']);
          if(s.pointerEvents==='none') changes.push(['pointer-events','auto']);
          if(s.touchAction==='none') changes.push(['touch-action','auto']);
          for(const [property,value] of changes) setStyle(root,property,value);
          removeInert(root);
        }
        return report(journal.length>before ? 'Supported root locks changed temporarily. Test scrolling and taps; other locks may remain.' : 'No additional supported root locks found. Backdrops, fixed positioning, modal state or event handlers may still block interaction.');
      }
      case 'undo': return report('Undo finished; '+undo()+' page changes or detached elements were left untouched.');
      case 'close': {
        const conflicts=undo(); closed=true; selected=null;trail=[];
        if(revealed)savedHider?.resume?.();
        window.removeEventListener('pagehide',expire);
        if(window.__slimElementInspector===api) delete window.__slimElementInspector;
        return {ok:true,message:'Closed; '+conflicts+' conflicts left untouched.'};
      }
      default: return report('Tap an element to inspect. Preview changes are temporary; Close restores unchanged preview edits.');
    }
  }};
  function expire() {
    undo(); closed=true; selected=null;trail=[];
    if(window.__slimElementInspector===api) delete window.__slimElementInspector;
  }
  window.addEventListener('pagehide',expire,{once:true});
  return api;
})
