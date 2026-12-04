// Demo acceptance against disposable local PostgreSQL/Spring Boot and the Release publish.
import { createRequire } from 'node:module';
import http from 'node:http';
import fs from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';
const require = createRequire(path.join(process.env.WORKSYNC_BROWSER_DEPS ?? '/private/tmp/worksync-browser-deps', 'package.json'));
const { chromium } = require('playwright');
const args = process.argv.slice(2);
const chooserOnly=args.includes('--chooser-only');
const rootIndex = args.indexOf('--publish-root');
const publishRoot = path.resolve(rootIndex >= 0 ? args[rootIndex+1] : 'frontend/bin/Release/net10.0/publish/wwwroot');
await fs.access(path.join(publishRoot,'index.html'));
const suffix=crypto.randomBytes(5).toString('hex');
const network='worksync-auth-ui-'+suffix, db=network+'-db', app=network+'-api';
const password=crypto.randomBytes(24).toString('base64url');
const docker=(...a)=>{try{return execFileSync('docker',a,{encoding:'utf8',stdio:['pipe','pipe','pipe']}).trim();}catch{throw new Error('Local Docker operation failed: '+a[0]);}};
const delay=ms=>new Promise(r=>setTimeout(r,ms)); // Test-only network/readiness simulation.
const signal=()=>{let resolve;const promise=new Promise(r=>resolve=r);return {promise,resolve};};
let apiBase;let browser;let page;let dbCreated=false,appCreated=false,networkCreated=false;
const server=http.createServer(async(req,res)=>{
 try {
  const pathname=decodeURIComponent(new URL(req.url,'http://local').pathname);
  if(pathname==='/appsettings.json'){res.setHeader('Content-Type','application/json');res.end(JSON.stringify({ApiBaseUrl:apiBase}));return;}
  let file=path.resolve(publishRoot,'.'+pathname);
  if(!file.startsWith(publishRoot+path.sep)&&file!==publishRoot){res.writeHead(403).end();return;}
  try {if((await fs.stat(file)).isDirectory())file=path.join(file,'index.html');}catch{file=path.join(publishRoot,'index.html');}
  const ext=path.extname(file);res.setHeader('Content-Type',({'.html':'text/html','.js':'text/javascript','.mjs':'text/javascript','.json':'application/json','.wasm':'application/wasm','.css':'text/css','.png':'image/png','.svg':'image/svg+xml','.woff2':'font/woff2'})[ext]??'application/octet-stream');
  res.setHeader('Cache-Control','no-store');res.end(await fs.readFile(file));
 }catch{res.writeHead(500).end();}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
const uiBase='http://127.0.0.1:'+server.address().port;
async function backend(pathname,body,bearer,method){
 const headers={'Content-Type':'application/json'};if(bearer)headers.Authorization='Bearer '+bearer;
 return fetch(apiBase+pathname,{method:method??(body===undefined?'GET':'POST'),headers,body:body===undefined?undefined:JSON.stringify(body)});
}
let passed=0;
try {
 docker('network','create',network);networkCreated=true;
 docker('run','--rm','-d','--name',db,'--network',network,'-e','POSTGRES_USER=auth_test','-e','POSTGRES_PASSWORD='+password,'-e','POSTGRES_DB=auth_test','postgres:17');dbCreated=true;
 docker('run','--rm','-d','--name',app,'--network',network,'-p','127.0.0.1::18765','-e','PORT=18765','-e','DB_URL=jdbc:postgresql://'+db+':5432/auth_test','-e','POSTGRES_USER=auth_test','-e','POSTGRES_PASSWORD='+password,'-e','JWT_SECRET='+crypto.randomBytes(48).toString('base64url'),'-e','SMTP_HOST=127.0.0.1','-e','SMTP_PORT=1','-e','SMTP_AUTH=false','-e','SMTP_FROM=browser@example.invalid','-e','CORS_ALLOWED_ORIGINS='+uiBase,process.env.WORKSYNC_BACKEND_IMAGE??'worksync-v2-wizard-v13:local');appCreated=true;
 const binding=docker('port',app,'18765/tcp');assert.match(binding,/^127\.0\.0\.1:\d+$/);apiBase='http://'+binding+'/api/v1/';
 let ready=false;
 for(let i=0;i<90;i++){
  try{const r=await fetch(apiBase+'users/me',{signal:AbortSignal.timeout(1500)});if(r.status===401){ready=true;break;}}catch{}
  await delay(250);
 }
 assert(ready,'Disposable backend failed to become ready');
 const accounts={};
 for(const label of ['admin','creator','manager','member','lead','qa','viewer','outsider']){
  const account={email:`demo-${suffix}-${label}@example.invalid`,password:crypto.randomBytes(24).toString('base64url')};
  const response=await backend('auth/register',{firstName:'Demo',lastName:label,phoneNumber:'+254712345678',...account});
  assert.equal(response.status,201,'Fixture registration failed');const user=await response.json();assert.match(user.id,/^[0-9a-f-]{36}$/i);account.id=user.id;
  if(label==='admin')docker('exec',db,'psql','-X','-U','auth_test','-d','auth_test','-v','ON_ERROR_STOP=1','-c',`UPDATE users SET status='ACTIVE', role='${label==='admin'?'ADMIN':'USER'}' WHERE id='${user.id}'`);
  accounts[label]=account;
 }
 const adminApproval=await backend('auth/login',{email:accounts.admin.email,password:accounts.admin.password});assert.equal(adminApproval.status,200);const approvalSession=await adminApproval.json();
 for(const label of ['creator','manager','member','lead','qa','viewer','outsider'])assert.equal((await backend('admin/users/'+accounts[label].id+'/approve',undefined,approvalSession.accessToken,'PATCH')).status,200);
 browser=await chromium.launch({executablePath:process.env.WORKSYNC_CHROME??'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
 const context=await browser.newContext();
 await context.route('**/*',r=>['127.0.0.1','localhost'].includes(new URL(r.request().url()).hostname)?r.continue():r.abort());
 page=await context.newPage();page.setDefaultTimeout(15000);
 const responseFor=predicate=>{const pending=page.waitForResponse(predicate);pending.catch(()=>{});return pending;};
 let creates=0,projectId;const errors=[];
 page.on('response',r=>{if(r.url()===apiBase+'projects'&&r.request().method()==='POST'){creates++;}});
 page.on('pageerror',()=>errors.push('Browser runtime error'));
 async function signIn(account){await page.goto(uiBase+'/login');await page.locator('#login-email').fill(account.email);await page.locator('#login-password').fill(account.password);await page.getByRole('button',{name:'Sign in',exact:true}).click();await page.waitForURL(account===accounts.admin?'**/dashboard':'**/projects');}
 async function logout(){const done=responseFor(r=>r.url()===apiBase+'auth/logout');await page.getByRole('button',{name:'Log Out',exact:true}).click();await page.getByRole('button',{name:'Log out',exact:true}).click();assert.equal((await done).status(),204);await page.waitForURL('**/login*');await page.locator('.mud-dialog').waitFor({state:'hidden'});}
 const snapshot=()=>page.evaluate(()=>JSON.parse(sessionStorage.getItem('worksync.auth.session')));
 const sidebar=()=>page.locator('.ws-sidebar');
 const metric=(label,value)=>page.locator('.ws-metric').filter({has:page.getByText(label,{exact:true})}).getByText(value,{exact:true}).waitFor();
 async function personalQueue(overview,label){await page.goto(uiBase+'/projects/'+projectId+'/'+overview);await page.locator('.ws-metric').filter({has:page.getByText(label,{exact:true})}).click();}
 async function openProjects(){const change=sidebar().getByRole('link',{name:'Switch project',exact:false});if(await change.count())await change.click();else await sidebar().getByRole('link',{name:'My Projects',exact:true}).click();await page.getByRole('heading',{name:'My Projects',exact:true}).waitFor();}

 async function noNewWorkspace(stage){assert.equal(await sidebar().locator('.ws-current-project').count(),0,stage+' prematurely activated a workspace');}
 async function adminOnly(){for(const label of ['Home','New project'])assert.equal(await sidebar().getByRole('link',{name:label,exact:true}).count(),0);assert.equal(await sidebar().locator('.ws-current-project').count(),0);await sidebar().getByRole('link',{name:'Administration Overview',exact:true}).waitFor();}
 const pass=label=>{passed++;console.log('PASS '+label);};


 assert.equal((await backend('admin/users/'+accounts.creator.id+'/permissions',{permissions:['PROJECT_CREATE']},approvalSession.accessToken,'PATCH')).status,200);
 const login=async label=>{const r=await backend('auth/login',{email:accounts[label].email,password:accounts[label].password});assert.equal(r.status,200);return (await r.json()).accessToken;};
 const ownerToken=await login('creator');const memberToken=await login('member');
 const created=await backend('projects',{name:'Usability '+suffix,methodology:'SIMPLE_TASKING'},ownerToken);assert.equal(created.status,201);projectId=(await created.json()).id;
 for(const [label,role,responsibility] of [['manager','MANAGER',null],['member','MEMBER','DEVELOPER'],['lead','MEMBER','TECHNICAL_LEAD'],['qa','MEMBER','QA_TESTER'],['viewer','VIEWER',null]])
  assert.equal((await backend('projects/'+projectId+'/members',{userId:accounts[label].id,role,responsibility},ownerToken)).status,201);
 assert.equal((await backend('projects/'+projectId+'/configuration',{enabledViews:['LIST','BOARD'],enabledWorkTypes:['TASK','BUG','EPIC','STORY']},ownerToken,'PATCH')).status,200);

 const shots='/private/tmp/worksync-v2-visual-after-'+suffix;await fs.mkdir(shots,{mode:0o700});
 const workPath='projects/'+projectId+'/work-items';
 async function createWork(body){const response=await backend(workPath,body,ownerToken);assert.equal(response.status,201);return response.json();}
 const story=await createWork({type:'STORY',title:'Parent story'});
 const task=await createWork({type:'TASK',title:'Task beneath story',parentId:story.id});
 const childResponse=await backend(workPath+'/'+task.id+'/subtasks',{title:'Visible nested subtask'},ownerToken);assert.equal(childResponse.status,201);const child=await childResponse.json();
 await signIn(accounts.creator);
 await page.goto(uiBase+'/projects/'+projectId+'/work-items/'+task.id);
 await page.getByRole('heading',{name:task.title,exact:true}).waitFor();
 await page.screenshot({path:path.join(shots,'task-detail-desktop.png'),fullPage:true});
 const childLink=page.getByRole('link',{name:child.title,exact:true});await childLink.waitFor();await childLink.focus();await page.keyboard.press('Enter');
 await page.waitForURL(u=>u.pathname.endsWith('/work-items/'+child.id));await page.getByRole('heading',{name:child.title,exact:true}).waitFor();assert.equal(await page.getByLabel('Subtask Title',{exact:true}).count(),0);
 pass('Story-parented Task displays its persisted subtask as a keyboard link without allowing another nesting level');
 await page.goto(uiBase+'/projects/'+projectId+'/planning');await page.getByRole('table').waitFor();await page.getByRole('row').filter({has:page.locator('.ws-plan-title').getByRole('link',{name:task.title,exact:true})}).getByRole('link',{name:story.title,exact:true}).waitFor();
 await page.screenshot({path:path.join(shots,'planning-desktop.png'),fullPage:true});pass('Planning displays the real supported parent without changing paginated records');
 await page.goto(uiBase+'/projects/'+projectId+'/board');await page.getByRole('navigation',{name:'Jump to board status'}).waitFor();assert.equal(await sidebar().getByRole('link',{name:'Views',exact:true}).getAttribute('aria-current'),'page');
 await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);
 await page.getByRole('navigation',{name:'Jump to board status'}).getByRole('link',{name:'IN PROGRESS',exact:true}).click();
 await page.waitForFunction(()=>document.querySelector('#board-IN_PROGRESS').getBoundingClientRect().top < innerHeight);
 await page.screenshot({path:path.join(shots,'board-mobile.png'),fullPage:true});pass('Mobile Board reaches In Progress without traversing To Do cards');
 await page.setViewportSize({width:1440,height:1000});
 await page.goto(uiBase+'/projects/new');await page.locator('#projectName').waitFor();await page.getByRole('button',{name:'Continue',exact:true}).click();await page.locator('#project-name-error').waitFor();
 await page.locator('#projectGoal').fill('Preserved description');await page.locator('#projectName').fill('Corrected name');await page.locator('#project-name-error').waitFor({state:'detached'});assert.equal(await page.locator('#projectName').getAttribute('aria-invalid'),'false');assert.equal(await page.locator('#projectGoal').inputValue(),'Preserved description');assert.equal(creates,0);
 await page.screenshot({path:path.join(shots,'wizard-corrected.png'),fullPage:true});pass('Correcting a required name clears the field error immediately, preserves input and sends no creation request');
 await page.goto(uiBase+'/projects/'+projectId+'/configuration');await page.getByLabel('Enable EPIC',{exact:true}).waitFor();await page.getByLabel('Enable EPIC',{exact:true}).uncheck();await page.getByText('Unsaved changes',{exact:true}).waitFor();await page.getByRole('button',{name:'Discard unsaved changes',exact:true}).click();assert(await page.getByLabel('Enable EPIC',{exact:true}).isChecked());
 await page.screenshot({path:path.join(shots,'configuration-desktop.png'),fullPage:true});pass('Configuration dirty state and local discard restore authoritative saved choices without a PATCH');

 const reported=await backend('projects/'+projectId+'/bugs',{title:'Evidence before verification',severity:'LOW',affectedArea:'UI',reproductionSteps:'Original report reproduction',expectedResult:'Expected result',actualResult:'Actual result'},ownerToken);assert.equal(reported.status,201);const bugId=(await reported.json()).id;const bugPath='projects/'+projectId+'/bugs/'+bugId;
 assert.equal((await backend(bugPath+'/triage',{outcome:'ACCEPTED'},ownerToken)).status,200);
 assert.equal((await backend(bugPath+'/assignee',{assigneeId:accounts.member.id},ownerToken,'PATCH')).status,200);
 assert.equal((await backend(bugPath+'/verifier',{verifierId:accounts.qa.id},ownerToken,'PATCH')).status,200);
 assert.equal((await backend(bugPath+'/start',undefined,memberToken,'POST')).status,200);
 assert.equal((await backend(bugPath+'/submit-fix',{fixSummary:'Submitted fix evidence retained verbatim',reference:'Local fixture'},memberToken)).status,200);
 await logout();await signIn(accounts.qa);await page.goto(uiBase+'/projects/'+projectId+'/bugs/'+bugId);await page.getByRole('heading',{name:'Latest submitted fix evidence',exact:true}).waitFor();assert(await page.getByRole('button',{name:'Submit Verification',exact:true}).isDisabled());
 const contrast=await page.locator('.mud-chip-color-warning').first().evaluate(e=>{const s=getComputedStyle(e);const lum=c=>{const rgb=c.match(/[\d.]+/g).slice(0,3).map(Number).map(v=>{v/=255;return v<=.04045?v/12.92:((v+.055)/1.055)**2.4;});return rgb[0]*.2126+rgb[1]*.7152+rgb[2]*.0722;};const a=lum(s.color),b=lum(s.backgroundColor);return {foreground:s.color,background:s.backgroundColor,ratio:(Math.max(a,b)+.05)/(Math.min(a,b)+.05)};});assert(contrast.ratio>=4.5);console.log('Rendered warning status contrast: '+JSON.stringify(contrast));
 const evidence=page.locator('.ws-evidence');assert((await evidence.textContent()).includes('Submitted fix evidence retained verbatim'));await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);
 assert((await evidence.boundingBox()).y < (await page.getByText('Verify Bug Fix',{exact:true}).boundingBox()).y);await page.screenshot({path:path.join(shots,'bug-evidence-mobile.png'),fullPage:true});await page.getByText('PASS (Close Bug)',{exact:true}).click();assert(await page.getByRole('button',{name:'Submit Verification',exact:true}).isEnabled());pass('Existing submitted evidence and safe participant names precede QA verification; a deliberate result is required');
 await page.setViewportSize({width:1440,height:1000});await logout();await signIn(accounts.creator);await page.goto(uiBase+'/projects/'+projectId+'/overview');await page.getByRole('navigation',{name:'Project next steps'}).getByRole('link',{name:'My Assigned Tasks',exact:false}).waitFor();await page.screenshot({path:path.join(shots,'owner-overview-desktop.png'),fullPage:true});pass('Owner overview exposes implemented permission-aware next steps');
 const milestoneResponse=await backend('projects/'+projectId+'/milestones',{title:'Terminal milestone confirmation',dueDate:'2026-12-04'},ownerToken);assert.equal(milestoneResponse.status,201);const milestoneId=(await milestoneResponse.json()).id;
 let milestonePatches=0;page.on('request',r=>{if(r.url().endsWith('/milestones/'+milestoneId)&&r.method()==='PATCH')milestonePatches++;});await page.goto(uiBase+'/projects/'+projectId+'/milestones');await page.getByRole('button',{name:'Mark achieved',exact:true}).click();await page.getByRole('button',{name:'Cancel achievement',exact:true}).click();assert.equal(milestonePatches,0);await page.getByRole('button',{name:'Mark achieved',exact:true}).click();const achievement=responseFor(r=>r.url().endsWith('/milestones/'+milestoneId)&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Confirm achievement',exact:true}).click();assert.equal((await achievement).status(),200);pass('Terminal milestone achievement requires confirmation; cancellation sends no PATCH');
 await logout();await signIn(accounts.viewer);await page.goto(uiBase+'/projects/'+projectId+'/delivery');await page.getByText('Awaiting published updates',{exact:true}).waitFor();assert.equal(await page.getByText('Project details',{exact:true}).count(),0);assert.equal(await page.getByText(task.title,{exact:true}).count(),0);await page.screenshot({path:path.join(shots,'viewer-desktop.png'),fullPage:true});pass('Viewer has an intentional unpublished delivery state with no internal detail scaffolding');
 await page.setViewportSize({width:768,height:1024});await page.emulateMedia({reducedMotion:'reduce'});assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));await page.setViewportSize({width:1440,height:1000});await page.waitForFunction(()=>{const e=document.querySelector('.ws-sidebar');return e&&e.getBoundingClientRect().left>=0&&e.getBoundingClientRect().right>0;});await page.screenshot({path:path.join(shots,'viewer-desktop-restored.png'),fullPage:true});pass('Intermediate width, reduced motion and desktop return preserve accessible layout and navigation');
 assert.equal(errors.length,0);console.log('After screenshots: '+shots);console.log('RESULT: '+passed+' targeted visual scenarios passed');
} catch(error) {
 if(page&&!page.isClosed())console.log('Usability diagnostic: '+JSON.stringify({path:new URL(page.url()).pathname,alerts:await page.locator('[role="alert"]').allTextContents()}));
 throw error;
} finally {
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
