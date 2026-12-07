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
 for(const label of ['admin','creator','member']){
  const account={email:`demo-${suffix}-${label}@example.invalid`,password:crypto.randomBytes(24).toString('base64url')};
  const response=await backend('auth/register',{firstName:'Demo',lastName:label,phoneNumber:'+254712345678',...account});
  assert.equal(response.status,201,'Fixture registration failed');const user=await response.json();assert.match(user.id,/^[0-9a-f-]{36}$/i);account.id=user.id;
  if(label==='admin')docker('exec',db,'psql','-X','-U','auth_test','-d','auth_test','-v','ON_ERROR_STOP=1','-c',`UPDATE users SET status='ACTIVE', role='${label==='admin'?'ADMIN':'USER'}' WHERE id='${user.id}'`);
  accounts[label]=account;
 }
 const adminApproval=await backend('auth/login',{email:accounts.admin.email,password:accounts.admin.password});assert.equal(adminApproval.status,200);const approvalSession=await adminApproval.json();
 for(const label of ['creator','member'])assert.equal((await backend('admin/users/'+accounts[label].id+'/approve',undefined,approvalSession.accessToken,'PATCH')).status,200);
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
 const visualShots='/private/tmp/worksync-wizard-polish-'+suffix;await fs.mkdir(visualShots,{mode:0o700});
 async function inspectStep(number){
  await page.locator('.wizard-primary-button:enabled').waitFor();
  for(const width of [1280,820,390]){
   await page.setViewportSize({width,height:900});
   if(width<960)await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);else await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===260);
   assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'Step '+number+' overflow at '+width);
   if(number>=4)assert(await page.evaluate(()=>{const notice=document.querySelector('.wizard-saved-notice'),chapter=document.querySelector('.wizard-chapter');if(!notice)return false;return getComputedStyle(chapter).display==='none'||notice.getBoundingClientRect().bottom<=chapter.getBoundingClientRect().top;}),'Saved notice must not cover the chapter number');
   if(number===2)assert.equal(await page.locator('.approach-card').first().evaluate(el=>getComputedStyle(el).display),'block');
   if(number===4)assert(await page.evaluate(()=>document.querySelector('.add-member-btn').getBoundingClientRect().bottom<=document.querySelector('.wizard-footer').getBoundingClientRect().top),'Team actions must not be covered by wizard navigation');
   const active=page.locator('.wizard-step[aria-current="step"]');assert.equal(await active.count(),1);assert((await active.getAttribute('aria-label')).startsWith(number+'.'));
   const action=page.getByRole('button',{name:number===6?'Save views and launch':'Continue',exact:true});await action.scrollIntoViewIfNeeded();assert(await action.isEnabled());await action.focus();assert(await action.evaluate(el=>el===document.activeElement));
   await page.evaluate(()=>window.scrollTo(0,0));await page.screenshot({path:path.join(visualShots,'step-'+number+'-'+width+'.png'),fullPage:true});
  }
  await page.setViewportSize({width:1280,height:900});pass('Step '+number+' has responsive layout, one current-step marker and keyboard-accessible next action');
 }


 assert.equal((await backend('admin/users/'+accounts.creator.id+'/permissions',{permissions:['PROJECT_CREATE']},approvalSession.accessToken,'PATCH')).status,200);
 const memberLogin=await backend('auth/login',{email:accounts.member.email,password:accounts.member.password});assert.equal(memberLogin.status,200);
 assert.equal((await backend('projects',{name:'No grant'},(await memberLogin.json()).accessToken)).status,403);
 pass('Real registration, Admin approval and explicit PROJECT_CREATE; non-grantee creation denied');
 await signIn(accounts.creator);
 await page.goto(uiBase+'/projects/new');
 const next=()=>page.getByRole('button',{name:'Continue',exact:true}).click();
 await inspectStep(1);
 await page.locator('#projectName').fill('V2 wizard '+suffix);
 await page.getByText('Optional project brief',{exact:true}).click();
 for(const [id,value] of [['projectGoal','Saved brief'],['requirements','Requirements'],['projectScope','Scope'],['deliverables','Deliverables'],['successCriteria','Success criteria']])await page.locator('#'+id).fill(value);
 await page.locator('#startDate').fill('2026-12-02');await page.locator('#targetDate').fill('2026-12-20');
 await next();await page.getByRole('heading',{name:'Management Methodology',exact:true}).waitFor();
 const agile=page.getByRole('button',{name:/Agile Planning/});assert(await agile.isDisabled());
 assert.equal(await page.getByRole('button',{name:/Visual board/}).count(),0);await inspectStep(2);
 await next();await page.getByRole('heading',{name:'Work Structure',exact:true}).waitFor();
 assert.equal(await page.getByLabel('Enable Tasks',{exact:true}).count(),0);assert.equal(await page.getByLabel('Enable Bugs',{exact:true}).count(),0);
 await page.getByLabel('Enable Epics',{exact:true}).check();await page.getByLabel('Enable Stories',{exact:true}).check();await inspectStep(3);
 // Mutate the outgoing request once: the real V2 backend must reject it, and the wizard retries the persisted ID.
 let rejectTypes=true;
 await page.route(apiBase+'projects/*/configuration',async route=>{
  if(rejectTypes&&route.request().method()==='PATCH'){
   rejectTypes=false;await route.continue({postData:JSON.stringify({enabledWorkTypes:['TASK']})});
  }else await route.continue();
 });
 const created=responseFor(r=>r.url()===apiBase+'projects'&&r.request().method()==='POST');
 await next();const cr=await created;assert.equal(cr.status(),201);projectId=(await cr.json()).id;
 await page.getByRole('alert').filter({hasText:'Invalid project request'}).waitFor();assert.equal(creates,1);
 assert.equal((await page.locator('#tool-EPIC').isChecked()),true);
 const session=await snapshot();
 let detail=await (await backend('projects/'+projectId,undefined,session.AccessToken)).json();
 assert.equal(detail.methodology,'SIMPLE_TASKING');assert.equal(detail.permissions.isOwner,true);assert.equal(detail.permissions.role,'MANAGER');
 assert.equal(detail.description,'Saved brief');assert.equal(detail.requirements,'Requirements');assert.equal(detail.scope,'Scope');assert.equal(detail.deliverables,'Deliverables');assert.equal(detail.successCriteria,'Success criteria');assert.equal(detail.startDate,'2026-12-02');assert.equal(detail.dueDate,'2026-12-20');
 pass('Methodology and all eight fields persist; real missing-BUG rejection retains project and selections');
 let rejectDirectory=true;
 await page.route(apiBase+'projects/*/eligible-users?*',async route=>{
  if(rejectDirectory){rejectDirectory=false;await route.fulfill({status:503,contentType:'application/json',body:'{}'});}else await route.continue();
 });
 await next();await page.getByRole('button',{name:'Retry eligible users',exact:true}).click();
 await page.locator('#approvedEmployee option[value="'+accounts.member.id+'"]').waitFor({state:'attached'});assert.equal(creates,1);await noNewWorkspace('Team step');
 pass('Failed eligible-user load retries the same persisted project');
 let cfg=await (await backend('projects/'+projectId+'/configuration',undefined,session.AccessToken)).json();
 assert.deepEqual([...cfg.enabledWorkTypes].sort(),['BUG','EPIC','STORY','TASK']);assert.deepEqual(cfg.enabledViews,[]);
 await page.locator('#approvedEmployee').selectOption(accounts.member.id);
 assert(await page.getByRole('button',{name:'Add to project',exact:false}).isDisabled());
 await page.locator('#memberResponsibility').selectOption('DEVELOPER');
 const add=responseFor(r=>r.url().endsWith('/members')&&r.request().method()==='POST');await page.getByRole('button',{name:'Add to project',exact:false}).click();assert.equal((await add).status(),201);
 await page.locator('.added-list').getByText('Demo member',{exact:true}).waitFor();
 await inspectStep(4);pass('Core/optional types persisted; real eligible user and required MEMBER responsibility assignment');
 let patches=0;const observe=r=>{if(r.method()==='PATCH'&&r.url().endsWith('/configuration'))patches++;};page.on('request',observe);
 await page.reload();await page.locator('#approvedEmployee').waitFor();assert.equal(patches,0);assert.equal(creates,1);
 await page.locator('.added-list').getByText('Demo member',{exact:true}).waitFor();
 await page.getByRole('button',{name:'Back',exact:true}).click();await next();await page.locator('#approvedEmployee').waitFor();assert.equal(creates,1);
 await next();await page.getByRole('heading',{name:'Review',exact:true}).waitFor();
 await page.getByText('Simple Tasking',{exact:true}).waitFor();await page.getByText(/This project is saved/).waitFor();
 await page.getByText(/Demo member · MEMBER DEVELOPER/).waitFor();await noNewWorkspace('Review');await inspectStep(5);await page.locator('.review-brief summary').click();for(const text of ['Saved brief','Requirements','Scope','Deliverables','Success criteria'])await page.locator('.review-brief dd').getByText(text,{exact:true}).waitFor();await page.locator('.review-brief summary').click();
 await next();await page.getByRole('heading',{name:'Views and Launch',exact:true}).waitFor();
 await page.getByLabel('Enable List view',{exact:true}).check();await page.getByLabel('Enable Board view',{exact:true}).check();
 await page.getByText(/Calendar and Gantt/).waitFor();await inspectStep(6);
 pass('Refresh and back/forward retain one project; Step 5 reviews saved basics, methodology and team; Step 6 selects both views');
 let rejectViews=true;
 await page.unroute(apiBase+'projects/*/configuration');
 await page.route(apiBase+'projects/*/configuration',async route=>{
  if(rejectViews&&route.request().method()==='PATCH'){rejectViews=false;await route.continue({postData:JSON.stringify({enabledViews:['CALENDAR']})});}else await route.continue();
 });
 const launch=()=>page.getByRole('button',{name:'Save views and launch',exact:true}).click();
 await launch();await page.getByRole('alert').filter({hasText:'Invalid project request'}).waitFor();await noNewWorkspace('Rejected views');
 cfg=await (await backend('projects/'+projectId+'/configuration',undefined,session.AccessToken)).json();assert.deepEqual(cfg.enabledViews,[]);
 assert.equal(creates,1);pass('Real backend rejects unavailable view; setup remains at Step 6 with no duplicate project or premature activation');
 let failPermissions=true;
 await page.route(apiBase+'projects/*/permissions/me',async route=>{
  if(failPermissions){failPermissions=false;await route.fulfill({status:503,contentType:'application/json',body:'{}'});}else await route.continue();
 });
 await launch();await page.getByRole('alert').waitFor();await noNewWorkspace('Failed permission refresh');assert.equal(creates,1);
 pass('Launch waits for fresh permissions and remains retryable after a network failure');
 await page.setViewportSize({width:390,height:844});
 await page.getByRole('heading',{name:'Views and Launch',exact:true}).waitFor();
 await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);
 console.log('Mobile layout diagnostics: '+JSON.stringify(await page.evaluate(()=>({viewport:innerWidth,width:document.documentElement.scrollWidth,overflow:[...document.querySelectorAll('.wizard-page,.wizard-stepper,.wizard-step,.wizard-footer,.module-row')].map(e=>({class:e.className,left:e.getBoundingClientRect().left,right:e.getBoundingClientRect().right})).filter(e=>e.right>innerWidth+1||e.left<0)}))));
 assert(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth+1),'Wizard must fit mobile viewport');
 await page.evaluate(()=>window.scrollTo(0,0));
 const screenshots=path.join('/private/tmp','worksync-v2-wizard-ui-'+suffix);await fs.mkdir(screenshots,{mode:0o700});await page.screenshot({path:path.join(screenshots,'mobile-views.png'),fullPage:true});
 await page.setViewportSize({width:1280,height:900});await page.screenshot({path:path.join(screenshots,'desktop-views.png'),fullPage:true});
 pass('Views and progress labels fit narrow screens; keyboard-accessible native controls retained');
 console.log('Synthetic UI screenshots: '+screenshots);console.log('Wizard redesign screenshots: '+visualShots);
 await launch();await page.waitForURL('**/projects/'+projectId+'/overview');
 await page.locator('.ws-current-project[data-active-project-id="'+projectId+'"]').waitFor();
 cfg=await (await backend('projects/'+projectId+'/configuration',undefined,session.AccessToken)).json();assert.deepEqual([...cfg.enabledViews].sort(),['BOARD','LIST']);assert.deepEqual([...cfg.enabledWorkTypes].sort(),['BUG','EPIC','STORY','TASK']);
 assert.equal(creates,1);pass('Successful view persistence and fresh permissions open the actual Owner overview');
 // Legacy checkpoint values are deliberately stale; backend state must win and GET recovery must not PATCH.
 await page.evaluate(({id,account})=>sessionStorage.setItem('worksync.project.setup.'+account,JSON.stringify({AccountId:account,ProjectId:id,Step:6,Members:[],ApproachId:'visual-board',Types:['BUG'],Views:['list-view']})),{id:projectId,account:accounts.creator.id});
 patches=0;await page.goto(uiBase+'/projects/new');await page.getByRole('heading',{name:'Review',exact:true}).waitFor();assert.equal(patches,0);assert.equal(creates,1);
 await page.getByText('Simple Tasking',{exact:true}).waitFor();await page.getByText(/Demo member · MEMBER DEVELOPER/).waitFor();await next();
 assert(await page.getByLabel('Enable Board view',{exact:true}).isChecked());assert(await page.getByLabel('Enable List view',{exact:true}).isChecked());
 await page.getByRole('button',{name:'Back',exact:true}).click();await page.getByRole('button',{name:'Back',exact:true}).click();await page.getByRole('button',{name:'Back',exact:true}).click();
 await page.getByRole('heading',{name:'Work Structure',exact:true}).waitFor();assert(await page.getByLabel('Enable Epics',{exact:true}).isChecked());assert(await page.getByLabel('Enable Stories',{exact:true}).isChecked());
 assert.equal(patches,0);assert.equal(creates,1);
 pass('Legacy Step 6/visual-board checkpoint migrates safely; stale cached types/views never overwrite authoritative backend configuration');
 await next();await next();await next();await launch();await page.waitForURL('**/projects/'+projectId+'/overview');
 const all=await (await backend('projects',undefined,session.AccessToken)).json();assert.equal(all.totalElements,1);assert.equal(all.content[0].id,projectId);
 const history=docker('exec',db,'psql','-X','-U','auth_test','-d','auth_test','-At','-c',`SELECT version||':'||success FROM flyway_schema_history WHERE version='13'`);assert.equal(history,'13:true');
 assert.equal(errors.length,0);pass('Flyway V13 successful; final project count is exactly one and no browser runtime errors');
 console.log('RESULT: '+passed+' browser scenarios passed');
} finally {
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
