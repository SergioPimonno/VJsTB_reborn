import {parseHTML,DOMParser} from 'linkedom';
import {readFile} from 'node:fs/promises';
import {pathToFileURL} from 'node:url';
import assert from 'node:assert/strict';
const base='C:/workspace/ave-portal-server-20261129/src/main/resources/static/';
const {document}=parseHTML(await readFile(base+'index.html','utf8'));
globalThis.document=document;
// LinkeDOM requires an explicit document around fragments; browsers add this structure automatically.
globalThis.DOMParser=class extends DOMParser {parseFromString(html,type){return super.parseFromString('<html><head></head><body>'+html+'</body></html>',type);}};
globalThis.window=new EventTarget();
let hash='#academy/text';
globalThis.location={search:'',pathname:'/',origin:'https://example.test',get hash(){return hash;},set hash(v){hash=v.startsWith('#')?v:'#'+v;window.dispatchEvent(new Event('hashchange'));}};
globalThis.history={replaceState(a,b,url){hash=url.slice(url.indexOf('#'));}};
const storage=new Map();globalThis.localStorage={getItem:k=>storage.get(k),setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
let role='USER',pendingTeam=true,pendingProposal=true,nativeCatalog=false,failQueueRefresh=false;
const requests=[];const exported=[];URL.createObjectURL=blob=>{exported.push(blob);return 'blob:test';};URL.revokeObjectURL=()=>{};
globalThis.fetch=async(path,options={})=>{
 requests.push({path,method:options.method||'GET',auth:options.headers?.Authorization,body:options.body});
 let data;
 if(path==='/academy/videos.json')data=JSON.parse(await readFile('C:/Development/VJsTB_reborn/outputs/portal-client-20261129/videos/catalog.json','utf8'));
 else if(path.startsWith('/academy/')||path==='/downloads/catalog.json'){
 data=JSON.parse(await readFile(base+path.slice(1),'utf8'));
 if(path==='/downloads/catalog.json'&&!nativeCatalog)data.files=data.files.filter(f=>(f.os||'windows')==='windows');
 }
 else if(path==='/api/auth/me')data={username:'Reviewer',teamName:'Fixture team',role,teamId:'t1'};
 else if(path==='/api/admin/team-requests'&&failQueueRefresh)throw new Error('offline after decision');
 else if(path==='/api/admin/team-requests')data=pendingTeam?[{id:'r1',requesterUsername:'<img src=x>',existingTeamId:'t1',status:'PENDING'}]:[];
 else if(path==='/api/admin/team-requests/r1/approve'){pendingTeam=false;data={status:'APPROVED'};}
 else if(path==='/api/proposals/pending')data=pendingProposal?[{id:'p1',authorUserId:'User',kind:'NEW_ITEM',libraryItemKind:'CABINET',draftJson:'{"name":"Fixture cabinet","widthMm":500}',justification:'New equipment'}]:[];
 else if(path==='/api/proposals/p1/reject'){pendingProposal=false;data={status:'REJECTED'};}
 else if(path==='/api/teams')data=[{id:'t1',name:'Fixture team'}];
 else if(path.startsWith('/api/projects'))data=[{id:'fixture',name:'<script>bad()</script>',revision:7,ownerUsername:'Reviewer'}];
 else if(path==='/api/portal/team')data=[{username:'Member',role:'USER'}];
 else if(path.startsWith('/api/library'))data={items:[{id:'cab',name:'Cabinet & safe',kind:'CABINET',deleted:false,payloadJson:'{"name":"Cabinet & safe","widthMm":500}'},{id:'frame',name:'Frame',kind:'STRUCTURE_FRAME',payloadJson:'{"name":"Frame","customField":17}'},{id:'del',name:'Removed',kind:'CABINET',deleted:true,payloadJson:'{}'}]};
 else if(path==='/api/cabinet-configs')data=[];
 else data=[];
 return new Response(JSON.stringify(data),{status:200,headers:{'content-type':'application/json'}});
};
const tick=async()=>{
 const deadline=Date.now()+5000;
 while(document.getElementById('tp-main').textContent.includes('Загрузка…')){
  assert.ok(Date.now()<deadline,'Page render did not complete');
  await new Promise(resolve=>setTimeout(resolve,10));
 }
};
await import(pathToFileURL(base+'portal.js').href);await tick();
assert.match(document.getElementById('tp-main').textContent,/ВидеоАкадемия/);
assert.equal(document.querySelectorAll('.a-chapter').length,31);
document.getElementById('format-video').click();await tick();
assert.equal(document.querySelectorAll('.a-video-card').length,31);
assert.match(document.getElementById('tp-main').textContent,/Видео готовится/);
const filter=key=>document.querySelector(`[data-availability="${key}"]`);
assert.equal(document.querySelectorAll('[data-availability]').length,3);
filter('available').click();assert.equal(document.querySelectorAll('.a-video-card').length,5);assert.equal(filter('available').getAttribute('aria-pressed'),'true');
assert.match(document.querySelector('.a-video-card strong').textContent,/первый проект/);
const search=document.getElementById('academy-search');search.value='ручные';search.oninput();assert.equal(document.querySelectorAll('.a-video-card').length,1);
filter('soon').click();assert.ok([...document.querySelectorAll('.a-availability')].every(x=>x.textContent.includes('готовится')));search.value='zz-no-such-lesson';search.oninput();assert.equal(document.querySelectorAll('.a-video-card').length,0);assert.match(document.getElementById('academy-list').textContent,/ничего не найдено/);
search.value='';search.oninput();assert.equal(document.querySelectorAll('.a-video-card').length,26);
filter('all').click();assert.equal(document.querySelectorAll('.a-video-card').length,31);
location.hash='academy/chains/video';await tick();assert.equal(document.querySelectorAll('video').length,1);assert.match(document.querySelector('video').getAttribute('src'),/c01-/);assert.match(document.querySelector('track').getAttribute('src'),/c01-.*\.vtt$/);

location.hash='academy/components/text';await tick();
assert.match(document.querySelector('.guide-body').textContent,/AVM/);
assert.equal(document.querySelectorAll('.a-outline a').length,31);
location.hash='projects';await tick();assert.match(document.getElementById('tp-main').textContent,/Войдите/);
const {setToken}=await import(pathToFileURL(base+'portal-api.js').href);setToken('test-token');
location.hash='projects';await tick();
assert.match(document.getElementById('tp-main').textContent,/<script>bad/);
assert.equal(document.getElementById('tp-main').querySelectorAll('script').length,0);
location.hash='libraries';await tick();assert.match(document.getElementById('tp-main').textContent,/Cabinet & safe/);
location.hash='team';await tick();assert.match(document.getElementById('tp-main').textContent,/Member/);
location.hash='configs';await tick();assert.match(document.getElementById('tp-main').textContent,/Доступных файлов нет/);
location.hash='downloads';await tick();assert.equal(document.querySelectorAll('a[download]').length,5);
assert.doesNotMatch(document.getElementById('tp-main').textContent,/Review/);
assert.match(document.querySelector('.a-hero a[download]').getAttribute('href'),/AudioVideo_Toolbox_/);
assert.ok(requests.every(r=>r.method==='GET'),'Read-only browsing must not write to API');
assert.ok(requests.filter(r=>r.path.startsWith('/api/')&&r.path!=='/api/auth/me').some(r=>r.auth==='Bearer test-token'));

assert.equal(document.querySelector('[data-page=moderation]').hidden,true);
location.hash='moderation';await tick();assert.match(document.getElementById('tp-main').textContent,/Модерация недоступна/);assert.equal(requests.filter(r=>r.path==='/api/admin/team-requests').length,0);
role='MODERATOR';location.hash='moderation';await tick();assert.equal(document.querySelector('[data-page=moderation]').hidden,false);
const main=document.getElementById('tp-main');assert.equal(main.querySelectorAll('[data-request]').length,1);assert.equal(main.querySelectorAll('img').length,0);
assert.equal(main.querySelector('[name=teamId]'),null);assert.ok(main.querySelector('[data-decision=escalate]'));
await main.onclick({target:main.querySelector('[data-request] [data-decision=approve]')});
assert.equal(main.querySelectorAll('[data-request]').length,0);assert.equal(requests.filter(r=>r.method==='PATCH').length,1);
role='ADMIN';location.hash='moderation';await tick();assert.ok(main.querySelector('[name=teamId]'));assert.equal(main.querySelector('[data-decision=escalate]'),null);
main.querySelector('[name=note]').value='Checked';
await main.onclick({target:main.querySelector('[data-proposal] [data-decision=reject]')});
assert.equal(main.querySelectorAll('[data-proposal]').length,0);assert.equal(JSON.parse(requests.find(r=>r.path==='/api/proposals/p1/reject').body).note,'Checked');
pendingTeam=true;role='MODERATOR';location.hash='moderation';await tick();failQueueRefresh=true;
await main.onclick({target:main.querySelector('[data-request] [data-decision=approve]')});
assert.equal(main.querySelector('[data-request] [data-decision=approve]').disabled,true);
assert.match(main.querySelector('[data-request] [role=status]').textContent,/Решение сохранено/);
failQueueRefresh=false;
location.hash='libraries';await tick();main.querySelector('#library-export').click();
let archive=JSON.parse(await exported.at(-1).text());assert.equal(archive.kind,'AVE_LIBRARY');assert.equal(archive.categories.cabinets[0].widthMm,500);assert.equal(archive.categories.structureFrames[0].customField,17);assert.equal(archive.sourceItems.length,2);
main.querySelector('#library-search').value='Frame';main.querySelector('#library-search').oninput();main.querySelector('#library-export').click();archive=JSON.parse(await exported.at(-1).text());assert.equal(archive.sourceItems.length,1);assert.equal(archive.categories.cabinets,undefined);
main.querySelector('#library-search').value='no-such-item';main.querySelector('#library-search').oninput();assert.equal(main.querySelector('#library-export').disabled,true);
const {libraryArchive}=await import(pathToFileURL(base+'portal-library.js').href);assert.throws(()=>libraryArchive([{id:'bad',kind:'CABINET',name:'broken',payloadJson:'invalid'}]),/Повреждены/);

nativeCatalog=true;location.hash='downloads';await tick();assert.equal(main.querySelectorAll('[data-os]').length,3);assert.equal(main.querySelectorAll('a[download]').length,5);
await main.onclick({target:main.querySelector('[data-os=macos]')});assert.equal(main.querySelectorAll('a[download]').length,3);assert.ok([...main.querySelectorAll('a[download]')].every(a=>a.getAttribute('href').includes('arm64')));assert.match(main.textContent,/Applications/);
await main.onclick({target:main.querySelector('[data-arch=x64]')});assert.ok([...main.querySelectorAll('a[download]')].every(a=>a.getAttribute('href').includes('x64')));
await main.onclick({target:main.querySelector('[data-os=linux]')});assert.equal(main.querySelectorAll('a[download]').length,2);assert.equal(main.querySelector('.a-hero'),null);
console.log(JSON.stringify({ok:true,checks:61,topics:31,windowsDownloads:5,macDownloadsPerCpu:3,linuxDownloads:2,requests:requests.length}));
