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
 const cr=await backend('projects',{name:'ZZ Original project '+suffix,methodology:'SIMPLE_TASKING'},ownerToken);assert.equal(cr.status,201);projectId=(await cr.json()).id;
 for(const [label,role,responsibility] of [['manager','MANAGER',null],['lead','MEMBER','TECHNICAL_LEAD'],['member','MEMBER','DEVELOPER'],['qa','MEMBER','QA_TESTER'],['viewer','VIEWER',null]])
  assert.equal((await backend('projects/'+projectId+'/members',{userId:accounts[label].id,role,responsibility},ownerToken)).status,201);
 // Exercise progress through actual authenticated APIs; no fixture-only frontend state.
 const tasksPath='projects/'+projectId+'/work-items';
 const createdTask=await backend(tasksPath,{type:'TASK',title:'Progress fixture',assigneeId:accounts.creator.id},ownerToken);assert.equal(createdTask.status,201);const mainTask=await createdTask.json();
 const unassignedTask=await backend(tasksPath,{type:'TASK',title:'Unassigned main task'},ownerToken);assert.equal(unassignedTask.status,201);
 const child=await backend(tasksPath+'/'+mainTask.id+'/subtasks',{title:'Excluded child',assigneeId:accounts.creator.id},ownerToken);assert.equal(child.status,201);
 for(const status of ['IN_PROGRESS','IN_REVIEW','DONE']){const moved=await backend(tasksPath+'/'+mainTask.id,{status},ownerToken,'PATCH');assert.equal(moved.status,200);}
 const counts=await backend('projects/'+projectId+'/task-progress',undefined,ownerToken);assert.equal(counts.status,200);assert.deepEqual(await counts.json(),{totalTasks:2,doneTasks:1});
 const cards=()=>page.locator('.ws-launcher-card');const openCard=id=>page.locator('.ws-project-open[data-project-id="'+id+'"]');
 const shots=path.join('/private/tmp','worksync-project-launcher-'+suffix);await fs.mkdir(shots,{mode:0o700});
 const fixtureIds=[];for(let i=0;i<100;i++){const name=i<2?'Duplicate project':i===2?'A long project name that should wrap across multiple lines without hiding its open action or breaking mobile layout '+suffix:'Project '+String(i).padStart(3,'0');const r=await backend('projects',{name},ownerToken);assert.equal(r.status,201);fixtureIds.push((await r.json()).id);}
 assert.equal((await backend('projects/'+fixtureIds[3]+'/archive',undefined,ownerToken,'PATCH')).status,200);assert.equal((await backend('projects/'+fixtureIds[99]+'/archive',undefined,ownerToken,'PATCH')).status,200);
 const progressRequests=[];page.on('request',r=>{if(r.url().endsWith('/task-progress'))progressRequests.push(r.url());});
 const listPages=[];page.on('response',r=>{if(r.url().startsWith(apiBase+'projects?'))listPages.push(new URL(r.url()).searchParams.get('page'));});
 await signIn(accounts.creator);await page.getByRole('heading',{name:'My Projects',exact:true}).waitFor();await cards().first().waitFor();assert.equal(await cards().count(),12);assert(listPages.includes('1'));assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),1);assert.equal(await page.getByText('Projects you belong to',{exact:true}).count(),0);await page.screenshot({path:path.join(shots,'desktop-launcher.png'),fullPage:true});pass('Cards show safe project data and preserve PROJECT_CREATE; all API pages load before display pagination');const actualOrder=await cards().evaluateAll(xs=>xs.map(x=>x.dataset.projectId));assert.deepEqual(actualOrder,fixtureIds.slice(87,99).reverse());await page.locator('.ws-launcher-progress').getByText('No tasks yet',{exact:true}).first().waitFor();assert(new Set(progressRequests).size<=12,'Progress must not eagerly load all projects');pass('Active projects keep true newest-created API order; the newest archived project does not displace active work');assert.equal(await page.locator('#project-total-count').textContent(),'101');assert.equal(await page.locator('#project-owned-count').textContent(),'101');assert.equal(await page.locator('#project-joined-count').textContent(),'0');await page.getByRole('button',{name:'Show projects I have joined',exact:true}).click();await page.getByRole('heading',{name:'No matching projects',exact:true}).waitFor();assert.equal(await page.locator('#project-total-count').textContent(),'101');await page.getByRole('button',{name:'Show projects I own',exact:true}).click();await cards().first().waitFor();assert.equal(await cards().count(),12);await page.getByRole('button',{name:'Show all projects',exact:true}).click();pass('Summary counts use the full membership collection and tile filters preserve correct ownership semantics');
 await page.getByRole('button',{name:'Next projects',exact:true}).click();await page.getByText(/Page 2 of/).waitFor();await page.getByLabel('Find a project',{exact:true}).fill('zz original');await openCard(projectId).waitFor();assert.equal(await cards().count(),1);await page.getByText(/Page 1 of 1/).waitFor();assert.equal(await page.locator('.ws-launcher-card').getByText('Owner',{exact:true}).count(),1);pass('Search finds a project beyond the first API and display pages and resets visible pagination');await page.locator('[data-task-progress="'+projectId+'"]').getByText('50%',{exact:true}).waitFor();await page.getByText('1 of 2 tasks done',{exact:true}).waitFor();await page.screenshot({path:path.join(shots,'task-progress-card.png'),fullPage:true});pass('Real task progress includes unassigned work, excludes subtasks and renders accurate completion');await page.route(apiBase+'projects/'+projectId+'/task-progress',r=>r.fulfill({status:503,contentType:'application/json',body:'{}'}));await page.reload();await page.getByLabel('Find a project',{exact:true}).fill('zz original');await page.getByText('Task progress unavailable',{exact:true}).waitFor();assert.equal(await page.locator('[data-task-progress="'+projectId+'"]').getByText('0%',{exact:true}).count(),0);await page.unroute(apiBase+'projects/'+projectId+'/task-progress');await page.reload();await page.getByLabel('Find a project',{exact:true}).fill('zz original');await page.locator('[data-task-progress="'+projectId+'"]').getByText('50%',{exact:true}).waitFor();pass('Progress failure does not invent zero completion; reloading recovers actual counts');
 await page.getByLabel('Find a project',{exact:true}).fill('Duplicate project');for(const id of fixtureIds.slice(0,2))await openCard(id).waitFor();assert.equal(await cards().count(),2);pass('Duplicate names remain separate records with stable project ID actions');await page.getByRole('button',{name:'List view',exact:true}).click();await page.locator('.ws-launcher-list').waitFor();assert.equal(await cards().count(),2);assert.equal(await page.getByLabel('Find a project',{exact:true}).inputValue(),'Duplicate project');await page.screenshot({path:path.join(shots,'launcher-list.png'),fullPage:true});await page.getByRole('button',{name:'Grid view',exact:true}).click();assert.equal(await page.locator('.ws-launcher-list').count(),0);pass('Grid and List use the same projects and preserve current filters');
 await page.getByLabel('Find a project',{exact:true}).fill('No project matches this');await page.getByRole('heading',{name:'No matching projects',exact:true}).waitFor();await page.getByRole('button',{name:'Clear filters',exact:true}).click();assert.equal(await cards().count(),12);await page.getByLabel('Project status',{exact:true}).selectOption('ARCHIVED');await page.waitForFunction(()=>document.querySelectorAll('.ws-launcher-card').length===2);assert.deepEqual(await cards().evaluateAll(xs=>xs.map(x=>x.dataset.projectId)),[fixtureIds[99],fixtureIds[3]]);assert.equal(await page.locator('.ws-launcher-card').getByText('Archived',{exact:true}).count(),2);pass('Empty search can be cleared and Archived filtering uses actual project status');
 await page.getByLabel('Project status',{exact:true}).selectOption('ALL');await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));await page.screenshot({path:path.join(shots,'mobile-launcher.png'),fullPage:true});await page.setViewportSize({width:1440,height:1000});pass('Cards, filters and actions fit mobile width without page overflow');
 await page.getByLabel('Find a project',{exact:true}).fill('ZZ Original');await openCard(projectId).focus();await page.keyboard.press('Enter');await page.waitForURL('**/'+projectId+'/overview');await page.locator('.ws-current-project[data-active-project-id="'+projectId+'"]').waitFor();pass('Keyboard project entry opens the authorised Owner workspace');
 for(const [label,role,route] of [['manager','Manager','overview'],['lead','Technical Lead','technical-overview'],['member','Developer','development-overview'],['qa','QA Tester','testing-overview'],['viewer','Viewer','delivery']]){await page.goto(uiBase+'/projects');await logout();const requestsBefore=progressRequests.length;await signIn(accounts[label]);await cards().first().waitFor();assert.equal(await cards().count(),1);await cards().getByText(role,{exact:true}).waitFor();assert.equal(await page.locator('#project-total-count').textContent(),'1');assert.equal(await page.locator('#project-owned-count').textContent(),'0');assert.equal(await page.locator('#project-joined-count').textContent(),'1');assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),0);if(label==='viewer'){assert.equal(await page.locator('[data-task-progress]').count(),0);assert.equal(progressRequests.length,requestsBefore,'Viewer must not request internal task progress');}else{await page.locator('[data-task-progress="'+projectId+'"]').getByText('50%',{exact:true}).waitFor();}await openCard(projectId).click();await page.waitForURL('**/'+projectId+'/'+route);pass(label+' sees only their project, correct role and role-specific landing without creation access');}
 await page.goto(uiBase+'/projects');await logout();await signIn(accounts.outsider);await page.getByRole('heading',{name:'Start your first project',exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),1);pass('Active account with creation permission and no memberships receives the correct first-project state');
 await page.goto(uiBase+'/projects');await logout();assert.equal((await backend('admin/users/'+accounts.outsider.id+'/permissions',{permissions:[]},approvalSession.accessToken,'PATCH')).status,200);await signIn(accounts.outsider);await page.getByRole('heading',{name:'No projects yet',exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),0);assert.equal(await cards().count(),0);pass('Active account without project access is not described as pending approval and cannot create');
 await logout();await signIn(accounts.admin);await adminOnly();await page.goto(uiBase+'/projects');await page.getByRole('heading',{name:'No projects yet',exact:true}).waitFor();assert.equal(await cards().count(),0);assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),0);pass('Admin landing and private-project isolation remain intact');
 await logout();await signIn(accounts.creator);let fail=true;await page.route(apiBase+'projects?*',async route=>{if(fail){fail=false;await route.fulfill({status:503,contentType:'application/json',body:'{}'});}else await route.continue();});await page.reload();await page.getByRole('alert').waitFor();assert.equal(await cards().count(),0);await page.getByRole('button',{name:'Try again',exact:true}).click();await cards().first().waitFor();assert.equal(await cards().count(),12);await page.unroute(apiBase+'projects?*');pass('Failed loading hides stale cards; retry restores the complete authorised collection');
 assert.equal((await backend('admin/users/'+accounts.manager.id+'/permissions',{permissions:['PROJECT_CREATE']},approvalSession.accessToken,'PATCH')).status,200);const managerCreateToken=await login('manager');const sharedResponse=await backend('projects',{name:'Joined collaboration project '+suffix},managerCreateToken);assert.equal(sharedResponse.status,201);const sharedId=(await sharedResponse.json()).id;assert.equal((await backend('projects/'+sharedId+'/members',{userId:accounts.creator.id,role:'MEMBER',responsibility:'DEVELOPER'},managerCreateToken)).status,201);await page.reload();await cards().first().waitFor();assert.equal(await page.locator('#project-total-count').textContent(),'102');assert.equal(await page.locator('#project-owned-count').textContent(),'101');assert.equal(await page.locator('#project-joined-count').textContent(),'1');await page.getByRole('button',{name:'Show projects I have joined',exact:true}).click();await openCard(sharedId).waitFor();assert.equal(await cards().count(),1);await cards().getByText('Developer',{exact:true}).waitFor();assert.equal(await page.locator('#project-owned-count').textContent(),'101');await openCard(sharedId).click();await page.waitForURL('**/'+sharedId+'/development-overview');await page.goto(uiBase+'/projects');await cards().first().waitFor();pass('Mixed ownership and joined membership produce accurate separate counts and the correct per-project role');
 await page.getByRole('link',{name:'New project',exact:true}).click();await page.locator('#projectName').fill('Launcher checkpoint '+suffix);await page.getByRole('button',{name:'Continue',exact:true}).click();await page.getByRole('heading',{name:'Management Methodology',exact:true}).waitFor();await page.getByRole('button',{name:'Continue',exact:true}).click();const newProject=responseFor(r=>r.url()===apiBase+'projects'&&r.request().method()==='POST');await page.getByRole('button',{name:'Continue',exact:true}).click();const newResponse=await newProject;assert.equal(newResponse.status(),201);const setupId=(await newResponse.json()).id;await page.locator('#approvedEmployee').waitFor();await page.getByRole('button',{name:'Exit setup',exact:true}).click();await page.waitForURL('**/home');await openCard(setupId).waitFor();assert.equal(await openCard(setupId).textContent(),'Resume setup');const beforeResume=creates;await openCard(setupId).click();await page.locator('#approvedEmployee').waitFor();assert.equal(creates,beforeResume);pass('Account-bound checkpoint card resumes the existing saved setup without creating a duplicate project');
 assert.equal(errors.length,0);console.log('Launcher screenshots: '+shots);console.log('RESULT: '+passed+' launcher browser scenarios passed');
} finally {
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
