(function(sites) {
  'use strict';
  if(window!==window.top || !Object.prototype.hasOwnProperty.call(sites,location.origin))return;
  const config=sites[location.origin], rules=config.rules, repair=config.restoreInteraction===true;
  if(!Array.isArray(rules)||rules.length>256)return;
  window.__slimSavedElementHides?.stop();
  let timer=null,stopped=false,paused=false;
  const changed=new Map(),observers=new Map(),rootChanges=new Map();
  const protectedNode=e=>!e||['HTML','BODY','HEAD','MAIN','SCRIPT','STYLE','META','LINK'].includes(e.tagName);
  function restore(e,entry) {
    if(e.style.getPropertyValue('display')!=='none'||e.style.getPropertyPriority('display')!=='important')return;
    if(entry.value)e.style.setProperty('display',entry.value,entry.priority);else e.style.removeProperty('display');
    if(!entry.hadStyle&&e.style.length===0)e.removeAttribute('style');
  }
  function schedule() { if(!stopped&&!paused&&timer===null)timer=setTimeout(apply,100); }
  function repairRoots() {
    for(const root of [document.documentElement,document.body].filter(Boolean)) {
      let entries=rootChanges.get(root);
      if(!entries){entries=new Map();rootChanges.set(root,entries);}
      const s=getComputedStyle(root), fixes=[];
      if(['hidden','clip'].includes(s.overflowX))fixes.push(['overflow-x','auto']);
      if(['hidden','clip'].includes(s.overflowY))fixes.push(['overflow-y','auto']);
      if(s.pointerEvents==='none')fixes.push(['pointer-events','auto']);
      if(s.touchAction==='none')fixes.push(['touch-action','auto']);
      for(const [key,value] of fixes) {
        if(!entries.has(key))entries.set(key,{value:root.style.getPropertyValue(key),priority:root.style.getPropertyPriority(key),hadStyle:root.hasAttribute('style')});
        root.style.setProperty(key,value,'important');
      }
      if(root.hasAttribute('inert')) {
        if(!entries.has('inert'))entries.set('inert',{value:root.getAttribute('inert')});root.removeAttribute('inert');
      }
    }
    for(const [root,entries] of rootChanges)if(!root.isConnected){restoreRoot(root,entries);rootChanges.delete(root);}
  }
  function restoreRoot(root,entries) {
    for(const [key,entry] of entries) {
      if(key==='inert'){if(!root.hasAttribute('inert'))root.setAttribute('inert',entry.value);continue;}
      if(root.style.getPropertyValue(key)!=='auto'||root.style.getPropertyPriority(key)!=='important')continue;
      if(entry.value)root.style.setProperty(key,entry.value,entry.priority);else root.style.removeProperty(key);
    }
    if(Array.from(entries.values()).some(e=>e.hadStyle===false)&&root.style.length===0)root.removeAttribute('style');
  }
  function watch(root) {
    if(observers.has(root)||observers.size>=32)return;
    const observer=new MutationObserver(records=>{
      if(records.some(r=>r.type!=='attributes'||r.attributeName!=='style'||(repair&&(r.target===document.body||r.target===document.documentElement))||
          (changed.has(r.target)&&(r.target.style.getPropertyValue('display')!=='none'||r.target.style.getPropertyPriority('display')!=='important'))))schedule();
    });
    observer.observe(root,{childList:true,subtree:true,attributes:true,attributeFilter:repair?['id','class','style','inert']:['id','class','style']});
    observers.set(root,observer);
  }
  function apply() {
    timer=null;if(stopped||paused)return;
    const matched=new Set();
    for(const path of rules) {
      if(!Array.isArray(path)||path.length<1||path.length>4)continue;
      let root=document,node=null;
      try {
        for(let i=0;i<path.length;i++) {
          const nodes=root.querySelectorAll(path[i]);
          if(nodes.length!==1){node=null;break;}
          node=nodes[0];
          if(protectedNode(node)){node=null;break;}
          if(i<path.length-1){root=node.shadowRoot;if(!root){node=null;break;}watch(root);}
        }
        if(node)matched.add(node);
      }catch(e){}
    }
    for(const [e,entry] of changed)if(!e.isConnected||!matched.has(e)){restore(e,entry);changed.delete(e);}
    for(const e of matched) {
      if(!changed.has(e)) {
        if(changed.size>=256)break;
        changed.set(e,{value:e.style.getPropertyValue('display'),priority:e.style.getPropertyPriority('display'),hadStyle:e.hasAttribute('style')});
      }
      if(e.style.getPropertyValue('display')!=='none'||e.style.getPropertyPriority('display')!=='important')e.style.setProperty('display','none','important');
    }
    for(const [root,observer] of observers)if(root!==document&&root.host&&!root.host.isConnected){observer.disconnect();observers.delete(root);}
    if(repair)repairRoots();
  }
  const api={refresh:schedule,pause(){
    if(stopped)return;paused=true;if(timer!==null)clearTimeout(timer);timer=null;
    for(const observer of observers.values())observer.disconnect();observers.clear();
    for(const [e,entry] of changed)restore(e,entry);changed.clear();
    for(const [root,entries] of rootChanges)restoreRoot(root,entries);rootChanges.clear();
  },resume(){if(stopped)return;paused=false;watch(document);apply();},stop(){
    if(stopped)return;api.pause();stopped=true;
    removeEventListener('pagehide',api.stop);document.removeEventListener('DOMContentLoaded',schedule);removeEventListener('load',schedule);
    if(window.__slimSavedElementHides===api)delete window.__slimSavedElementHides;
  }};
  window.__slimSavedElementHides=api;
  addEventListener('pageshow',function(e){if(e.persisted)location.reload();});
  watch(document);apply();document.addEventListener('DOMContentLoaded',schedule);addEventListener('load',schedule);addEventListener('pagehide',api.stop,{once:true});
})
