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
 assert.equal((await backend('admin/users/'+accounts.outsider.id+'/permissions',{permissions:['PROJECT_CREATE']},approvalSession.accessToken,'PATCH')).status,200);
 const login=async label=>{const r=await backend('auth/login',{email:accounts[label].email,password:accounts[label].password});assert.equal(r.status,200);return (await r.json()).accessToken;};
 const ownerToken=await login('creator');
 const cr=await backend('projects',{name:'V2 configuration '+suffix,methodology:'SIMPLE_TASKING'},ownerToken);assert.equal(cr.status,201);projectId=(await cr.json()).id;
 for(const [label,role,responsibility] of [['manager','MANAGER',null],['lead','MEMBER','TECHNICAL_LEAD'],['member','MEMBER','DEVELOPER'],['qa','MEMBER','QA_TESTER'],['viewer','VIEWER',null]])
  assert.equal((await backend('projects/'+projectId+'/members',{userId:accounts[label].id,role,responsibility},ownerToken)).status,201);
 const configPath='projects/'+projectId+'/configuration';
 const readConfig=async()=>{const session=page.url().startsWith(uiBase)?await snapshot():null;const r=await backend(configPath,undefined,session?.AccessToken??ownerToken);assert.equal(r.status,200);return r.json();};
 let configuration=await readConfig();assert.deepEqual(configuration.enabledWorkTypes.slice().sort(),['BUG','TASK']);
 await signIn(accounts.creator);await page.goto(uiBase+'/projects/'+projectId+'/configuration');
 const panel=()=>page.getByRole('region',{name:'Project configuration settings'});
 const save=()=>page.getByRole('button',{name:'Save configuration',exact:true});
 const changed=()=>responseFor(r=>r.url()===apiBase+configPath&&r.request().method()==='PATCH');
 const shots='/private/tmp/worksync-v2-config-ui-'+suffix;await fs.mkdir(shots,{mode:0o700});
 const configReady=()=>page.locator('[data-testid="project-methodology"]').waitFor();
 await configReady();await page.locator('[data-testid="project-methodology"]').getByText('Simple Tasking',{exact:true}).waitFor();
 for(const type of ['TASK','BUG']){assert.equal(await page.getByLabel('Enable '+type,{exact:true}).count(),0);await page.locator('[data-core-type="'+type+'"]').getByText('Core',{exact:true}).waitFor();}
 assert.equal(await panel().getByRole('combobox').count(),0);assert.equal(await panel().getByRole('switch').count(),4);assert.equal(await panel().getByLabel('Enable AGILE_PLANNING',{exact:true}).count(),0);
 await page.screenshot({path:path.join(shots,'desktop-configuration.png'),fullPage:true});
 pass('Persisted SIMPLE_TASKING displayed read-only; TASK/BUG have Core labels and no toggles');
 let configWrites=0;page.on('request',r=>{if(r.url()===apiBase+configPath&&r.method()==='PATCH')configWrites++;});
 await page.getByLabel('Enable EPIC',{exact:true}).check();await page.getByLabel('Enable STORY',{exact:true}).check();
 await page.getByLabel('Enable LIST',{exact:true}).check();await page.getByLabel('Enable BOARD',{exact:true}).check();
 assert.equal(configWrites,0);let saved=changed();await save().click();let result=await saved;assert.equal(result.status(),200);
 const sent=result.request().postDataJSON();assert.deepEqual(sent.enabledWorkTypes.slice().sort(),['BUG','EPIC','STORY','TASK']);assert.deepEqual(sent.enabledViews.slice().sort(),['BOARD','LIST']);
 await page.getByText('Project configuration saved.',{exact:true}).waitFor();
 configuration=await readConfig();assert.deepEqual(configuration.enabledViews.slice().sort(),['BOARD','LIST']);
 const beforeDiscard=configWrites;await page.getByLabel('Enable EPIC',{exact:true}).uncheck();await page.getByText('Unsaved changes',{exact:true}).waitFor();await page.getByRole('button',{name:'Discard unsaved changes',exact:true}).click();assert(await page.getByLabel('Enable EPIC',{exact:true}).isChecked());assert.equal(configWrites,beforeDiscard);pass('Toggles stage changes without automatic writes; Discard restores persisted selections');
 await page.reload();await configReady();for(const option of ['EPIC','STORY','LIST','BOARD'])assert(await page.getByLabel('Enable '+option,{exact:true}).isChecked());
 pass('Owner saves both optional structures and both Views; explicit PATCH includes core types and survives reload');
 const story=await backend('projects/'+projectId+'/work-items',{type:'STORY',title:'Existing optional story'},ownerToken);assert.equal(story.status,201);const storyId=(await story.json()).id;
 await page.getByLabel('Enable STORY',{exact:true}).uncheck();saved=changed();await save().click();assert.equal((await saved).status(),200);await page.getByText('Project configuration saved.',{exact:true}).waitFor();
 assert.equal((await backend('projects/'+projectId+'/work-items',{type:'STORY',title:'Disabled story'},ownerToken)).status,409);
 assert.equal((await backend('projects/'+projectId+'/work-items/'+storyId,undefined,ownerToken)).status,200);
 assert.equal((await backend('projects/'+projectId+'/work-items/'+storyId,{status:'IN_PROGRESS'},ownerToken,'PATCH')).status,200);
 assert.equal((await backend(configPath,{enabledWorkTypes:['TASK']},ownerToken,'PATCH')).status,400);
 pass('Disabling optional STORY blocks new creation while existing records and authorized progress remain intact');
 // Hold a genuine outgoing save until the UI exposes its busy state; no arbitrary timing delays.
 const held=signal(), releaseSave=signal();
 await page.route(apiBase+configPath,async route=>{
  if(route.request().method()==='PATCH'){held.resolve();await releaseSave.promise;await route.continue();}else await route.continue();
 });
 const pendingSave=changed();await save().click();await held.promise;
 assert(await page.getByRole('button',{name:'Saving configuration…',exact:true}).isDisabled());
 for(const option of ['EPIC','STORY','LIST','BOARD'])assert(await page.getByLabel('Enable '+option,{exact:true}).isDisabled());
 releaseSave.resolve();assert.equal((await pendingSave).status(),200);await page.getByText('Project configuration saved.',{exact:true}).waitFor();await page.unroute(apiBase+configPath);
 pass('An in-flight save disables duplicate submission and all editable options until persistence completes');
 let failSave=true;
 await page.route(apiBase+configPath,async route=>{
  if(failSave&&route.request().method()==='PATCH'){failSave=false;await route.continue({postData:JSON.stringify({enabledWorkTypes:[]})});}else await route.continue();
 });
 await page.getByLabel('Enable STORY',{exact:true}).check();saved=changed();await save().click();assert.equal((await saved).status(),400);
 await page.getByRole('alert').filter({hasText:'Invalid project request'}).waitFor();assert(await page.getByLabel('Enable STORY',{exact:true}).isChecked());assert(await save().isEnabled());
 assert(!(await readConfig()).enabledWorkTypes.includes('STORY'));
 saved=changed();await save().click();assert.equal((await saved).status(),200);await page.getByText('Project configuration saved.',{exact:true}).waitFor();
 pass('Real backend validation error keeps the form and unsaved selection available for a successful retry');
 await page.unroute(apiBase+configPath);
 let denySave=true;
 await page.route(apiBase+configPath,async route=>{
  if(denySave&&route.request().method()==='PATCH'){denySave=false;await route.fulfill({status:403,contentType:'application/json',body:JSON.stringify({code:'PROJECT_ACCESS_DENIED',message:'Project access denied'})});}else await route.continue();
 });
 await save().click();await page.getByRole('alert').waitFor();assert.equal(await page.locator('[data-testid="project-methodology"]').count(),0);assert.equal(await save().count(),0);
 await page.getByRole('button',{name:'Retry configuration',exact:true}).click();await configReady();await page.unroute(apiBase+configPath);
 pass('An authorization-denied save hides cached internal configuration and requires a fresh access check');
 let failLoad=true;
 await page.route(apiBase+configPath,async route=>{
  if(failLoad&&route.request().method()==='GET'){failLoad=false;await route.fulfill({status:503,contentType:'application/json',body:'{}'});}else await route.continue();
 });
 await page.reload();await page.getByRole('button',{name:'Retry configuration',exact:true}).click();await configReady();assert(await page.getByLabel('Enable STORY',{exact:true}).isChecked());await page.unroute(apiBase+configPath);
 pass('Load failure offers retry and restores authoritative configuration without fabricated defaults');
 await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);
 assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'Configuration page must fit a mobile viewport');
 await page.getByLabel('Enable BOARD',{exact:true}).focus();await page.keyboard.press('Space');assert(!(await page.getByLabel('Enable BOARD',{exact:true}).isChecked()));
await page.evaluate(()=>window.scrollTo(0,0));await page.screenshot({path:path.join(shots,'mobile-configuration.png'),fullPage:true});
 const reviewBug=await backend('projects/'+projectId+'/bugs',{title:'UI review bug',severity:'LOW',affectedArea:'Review',reproductionSteps:'Synthetic fixture',expectedResult:'Expected',actualResult:'Actual'},ownerToken);assert.equal(reviewBug.status,201);
 // Review adjacent screens without changing their behavior or treating known UX defects as passing assertions.
 for(const [route,heading] of [['team','Team & Access'],['milestones','Milestones'],['planning','Planning'],['bugs','Bugs']]){
  await page.goto(uiBase+'/projects/'+projectId+'/'+route);await page.getByRole('heading',{name:heading,exact:true}).waitFor();
  if(route==='team')await page.locator('table tbody tr').first().waitFor();
  if(route==='planning'||route==='bugs'){
   const title=route==='planning'?'Existing optional story':'UI review bug';
   const row=page.getByText(title,{exact:true}).locator('xpath=ancestor::tr');await row.waitFor();
   console.log('UI REVIEW keyboard '+route+' '+JSON.stringify(await row.evaluate(e=>({tabindex:e.getAttribute('tabindex'),interactiveDescendants:e.querySelectorAll('a,button,input,select,[tabindex="0"]').length}))));
  }
  const review=await page.evaluate(()=>({viewport:innerWidth,width:document.documentElement.scrollWidth}));
  console.log('UI REVIEW '+route+' '+JSON.stringify(review));await page.screenshot({path:path.join(shots,'mobile-'+route+'.png'),fullPage:true});
 }
 await page.setViewportSize({width:1280,height:900});
 pass('Configuration fits mobile and optional controls work with the keyboard');console.log('Synthetic UI screenshots: '+shots);
 await logout();await signIn(accounts.manager);await page.goto(uiBase+'/projects/'+projectId+'/configuration');await configReady();
 await page.getByLabel('Enable BOARD',{exact:true}).uncheck();saved=changed();await save().click();assert.equal((await saved).status(),200);await page.getByText('Project configuration saved.',{exact:true}).waitFor();
 assert.deepEqual((await readConfig()).enabledViews,['LIST']);
 pass('Additional Manager can update Views and preserves mandatory and optional work types');
 for(const label of ['lead','member','qa']){
  await logout();await signIn(accounts[label]);await page.goto(uiBase+'/projects/'+projectId+'/configuration');await configReady();
  assert.equal(await save().count(),0);for(const option of ['EPIC','STORY','LIST','BOARD'])assert(await page.getByLabel('Enable '+option,{exact:true}).isDisabled());
  assert.equal(await sidebar().getByRole('link',{name:'Project Configuration',exact:true}).count(),0);
  const t=await login(label);assert.equal((await backend(configPath,undefined,t)).status,200);assert.equal((await backend(configPath,{enabledViews:[]},t,'PATCH')).status,403);
  pass(label+' can read through an authorized direct route, has no configuration navigation or mutation controls, and backend denies PATCH');
 }
 for(const label of ['viewer','outsider','admin']){
  await logout();await signIn(accounts[label]);await page.goto(uiBase+'/projects/'+projectId+'/configuration');await page.getByRole('alert').waitFor();
  assert.equal(await page.locator('[data-testid="project-methodology"]').count(),0);assert.equal(await page.locator('[data-core-type]').count(),0);assert.equal(await save().count(),0);
  const t=await login(label);assert.equal((await backend(configPath,undefined,t)).status,label==='viewer'?403:404);assert.equal((await backend(configPath,{enabledViews:[]},t,'PATCH')).status,label==='viewer'?403:404);
  pass(label+' cannot access internal configuration; project and organization roles alone grant no bypass');
 }
 // Use the current Owner session; the earlier browser logout may have revoked the setup token.
 await logout();await signIn(accounts.creator);const currentOwnerToken=(await snapshot()).AccessToken;
 assert.equal((await backend('projects/'+projectId+'/archive',undefined,currentOwnerToken,'PATCH')).status,200);
 await page.goto(uiBase+'/projects/'+projectId+'/configuration');await configReady();await page.getByText('Archived project: configuration is read-only.',{exact:true}).waitFor();
 assert.equal(await save().count(),0);for(const option of ['EPIC','STORY','LIST','BOARD'])assert(await page.getByLabel('Enable '+option,{exact:true}).isDisabled());
 assert.equal((await backend(configPath,{enabledViews:[]},currentOwnerToken,'PATCH')).status,409);
 pass('Archived configuration remains readable but all UI mutations and backend PATCH are blocked');
 assert.equal(errors.length,0);console.log('RESULT: '+passed+' configuration browser scenarios passed');
} finally {
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
