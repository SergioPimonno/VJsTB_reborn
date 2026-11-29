import assert from 'node:assert/strict';
import fs from 'node:fs';
import {pathToFileURL} from 'node:url';
import {Worker} from 'node:worker_threads';
const staticDir=process.argv[2],fixturePath=process.argv[3];
const {buildProjectView}=await import(pathToFileURL(staticDir+'/portal-project.js'));
const cases=JSON.parse(fs.readFileSync(fixturePath,'utf8'));
let compared=0;
function close(actual,expected,path){
 if(typeof expected==='number'){assert.ok(Number.isFinite(actual)&&Math.abs(actual-expected)<1e-6,`${path}: ${actual} != ${expected}`);compared++;}
 else if(Array.isArray(expected)){assert.equal(actual?.length,expected.length,path+' length');expected.forEach((v,i)=>close(actual[i],v,`${path}[${i}]`));}
 else if(expected&&typeof expected==='object')for(const [key,value]of Object.entries(expected))close(actual?.[key],value,`${path}.${key}`);
 else assert.equal(actual,expected,path);
}
for(const fixture of cases){const before=JSON.stringify(fixture.project),view=buildProjectView(fixture.project);assert.deepEqual(view.warnings,[],fixture.name);assert.equal(view.screens.length,1);close(view.screens[0],fixture.expected,fixture.name);assert.equal(JSON.stringify(fixture.project),before);console.log('PASS desktop parity:',fixture.name);}
const project=structuredClone(cases[0].project),scene=project.scenes[0],s=scene.screens[0];scene.stageVizLayouts=[];s.posXMm=330;s.posYMm=600;
let view=buildProjectView(project);assert.equal(view.setupCount,1);assert.equal(view.screens.length,1);assert.deepEqual(view.screens[0].meshes[0].vertices[3],[330,1500,0]);
const hidden=structuredClone(cases[0].project);hidden.scenes[0].stageVizLayouts[0].placements[0].visible=false;assert.equal(buildProjectView(hidden).screens.length,0);
const missing=structuredClone(project);delete missing.visualizationLibrary;assert.equal(buildProjectView(missing).screens.length,0);assert.equal(buildProjectView(missing).warnings.length,1);
const item={kind:'CABINET',id:s.cabinetTypeId,payloadJson:JSON.stringify(project.visualizationLibrary.cabinetTypes[0])};assert.equal(buildProjectView(missing,[item]).screens.length,1);
item.deleted=true;assert.equal(buildProjectView(missing,[item]).screens.length,0);
const old=structuredClone(project);delete old.scenes[0].screens[0].cabinets;assert.equal(buildProjectView(old).screens[0].meshes.filter(m=>m.cabinet).length,s.cols*s.rows);
old.scenes[0].screens[0].cabinets=[];assert.equal(buildProjectView(old).screens.length,0);
assert.throws(()=>buildProjectView(project,[],{sceneId:'missing'}));
const workerUrl=pathToFileURL(staticDir+'/portal-project-worker.js').href;
const worker=new Worker(`const {parentPort}=require('node:worker_threads');globalThis.self={postMessage:v=>parentPort.postMessage(v)};import(${JSON.stringify(workerUrl)}).then(()=>parentPort.on('message',data=>self.onmessage({data})));`,{eval:true});
const result=await new Promise((resolve,reject)=>{worker.once('message',resolve);worker.once('error',reject);worker.postMessage({project:JSON.stringify(project),items:[],options:{revision:3}});});await worker.terminate();assert.equal(result.error,undefined);assert.deepEqual(result.view,{...view,revision:3});
console.log(`PASS ${compared} numeric parity checks, JSON fallbacks, visibility, private library, real worker`);
