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
 docker('run','--rm','-d','--name',app,'--network',network,'-p','127.0.0.1::18765','-e','PORT=18765','-e','DB_URL=jdbc:postgresql://'+db+':5432/auth_test','-e','POSTGRES_USER=auth_test','-e','POSTGRES_PASSWORD='+password,'-e','JWT_SECRET='+crypto.randomBytes(48).toString('base64url'),'-e','SMTP_HOST=127.0.0.1','-e','SMTP_PORT=1','-e','SMTP_AUTH=false','-e','SMTP_FROM=browser@example.invalid','-e','CORS_ALLOWED_ORIGINS='+uiBase,process.env.WORKSYNC_BACKEND_IMAGE??'worksync-render-review:local');appCreated=true;
 const binding=docker('port',app,'18765/tcp');assert.match(binding,/^127\.0\.0\.1:\d+$/);apiBase='http://'+binding+'/api/v1/';
 let ready=false;
 for(let i=0;i<90;i++){
  try{const r=await fetch(apiBase+'users/me',{signal:AbortSignal.timeout(1500)});if(r.status===401){ready=true;break;}}catch{}
  await delay(250);
 }
 assert(ready,'Disposable backend failed to become ready');
 const accounts={};
 for(const label of ['admin','creator','manager','member','lead','qa','viewer','extra']){
  const account={email:`demo-${suffix}-${label}@example.invalid`,password:crypto.randomBytes(24).toString('base64url')};
  const response=await backend('auth/register',{firstName:'Demo',lastName:label,phoneNumber:'+254712345678',...account});
  assert.equal(response.status,201,'Fixture registration failed');const user=await response.json();assert.match(user.id,/^[0-9a-f-]{36}$/i);account.id=user.id;
  if(label!=='creator')docker('exec',db,'psql','-X','-U','auth_test','-d','auth_test','-v','ON_ERROR_STOP=1','-c',`UPDATE users SET status='ACTIVE', role='${label==='admin'?'ADMIN':'USER'}' WHERE id='${user.id}'`);
  accounts[label]=account;
 }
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
 async function adminOnly(){for(const label of ['Home','My Projects','New project'])assert.equal(await sidebar().getByRole('link',{name:label,exact:true}).count(),0);assert.equal(await sidebar().locator('.ws-current-project').count(),0);await sidebar().getByRole('link',{name:'Administration Overview',exact:true}).waitFor();}
 const pass=label=>{passed++;console.log('PASS '+label);};
 await signIn(accounts.admin);await adminOnly();pass('ACTIVE ADMIN sees Administration only, never personal or project navigation');
 await page.getByRole('link',{name:'Account Approvals',exact:true}).click();
 await page.locator('tr').filter({hasText:accounts.creator.email}).getByRole('button',{name:'Review request'}).click();
 await page.getByRole('button',{name:'Approve user',exact:true}).click();
 const approved=responseFor(r=>r.url().endsWith('/'+accounts.creator.id+'/approve'));
 await page.getByRole('button',{name:'Confirm approve',exact:true}).click();assert.equal((await approved).status(),200);
 await page.getByRole('button',{name:'Grant access',exact:true}).waitFor();
 const granted=responseFor(r=>r.url().endsWith('/'+accounts.creator.id+'/permissions')&&r.request().method()==='PATCH');
 await page.getByRole('button',{name:'Grant access',exact:true}).click();assert.equal((await granted).status(),200);await page.locator('.mud-dialog').waitFor({state:'hidden'});
 pass('Admin approval and explicit PROJECT_CREATE grant through real HTTP UI');
 await logout();await signIn(accounts.creator);await noNewWorkspace('No-project account');await sidebar().getByRole('link',{name:'My Projects',exact:true}).waitFor();pass('ACTIVE USER with PROJECT_CREATE and no projects has personal navigation only');await page.getByRole('link',{name:'New project',exact:true}).first().click();await noNewWorkspace('Step 1');
 await page.locator('#projectName').fill('Demo Integration '+suffix);await page.locator('#projectGoal').fill('Persist the actual project brief');await page.locator('#requirements').fill('Initial requirements');await page.locator('#projectScope').fill('Initial scope');await page.locator('#deliverables').fill('Initial deliverables');await page.locator('#successCriteria').fill('Initial success criteria');await page.locator('#startDate').fill('2026-12-01');await page.locator('#targetDate').fill('2026-12-15');
 const next=()=>page.getByRole('button',{name:'Continue',exact:true}).click();
 await next();await page.getByText('STEP 2 OF 6',{exact:false}).first().waitFor();await noNewWorkspace('Step 2');await next();await noNewWorkspace('Step 3');await page.getByLabel('Enable Epics',{exact:true}).check();await page.getByLabel('Enable Stories',{exact:true}).check();
 // One failed directory load must leave the already-persisted project reusable.
 let failDirectory=true;const failOnce=async route=>{if(failDirectory){failDirectory=false;await route.fulfill({status:503,contentType:'application/json',body:'{}'});}else await route.continue();};
 await page.route(apiBase+'projects/*/eligible-users?*',failOnce);
 const created=responseFor(r=>r.url()===apiBase+'projects'&&r.request().method()==='POST');await next();const result=await created;if(result.status()!==201){const e=await result.json();console.log(JSON.stringify({code:e.code,message:e.message,fieldErrors:e.fieldErrors}));}assert.equal(result.status(),201);projectId=(await result.json()).id;
 await page.getByRole('button',{name:'Retry eligible users'}).waitFor();await page.getByRole('button',{name:'Retry eligible users'}).click();
 await page.locator('#approvedEmployee option').filter({hasText:'Demo member'}).waitFor({state:'attached'});await page.unrouteAll({behavior:'wait'});
 assert.equal(creates,1);await noNewWorkspace('Step 4');pass('Steps 1–3 create exactly once; Step 4 directory failure retries the same persisted project');
 const session=await snapshot();const memberShape=await backend('projects/'+projectId+'/members?page=0&size=1',undefined,session.AccessToken);assert.equal(memberShape.status,200);const shape=await memberShape.json();assert('displayName' in shape.content[0]);assert(!('email' in shape.content[0]));const saved=await backend('projects/'+projectId,undefined,session.AccessToken);assert.equal(saved.status,200);const details=await saved.json();assert.equal(details.description,'Persist the actual project brief');assert.equal(details.dueDate,'2026-12-15');assert.equal(details.requirements,'Initial requirements');assert.equal(details.scope,'Initial scope');assert.equal(details.deliverables,'Initial deliverables');assert.equal(details.successCriteria,'Initial success criteria');pass('All eight supported project fields persist with the real DTO contract');
 for(const [label,role,responsibility] of [['manager','MANAGER',null],['member','MEMBER','DEVELOPER'],['lead','MEMBER','TECHNICAL_LEAD'],['qa','MEMBER','QA_TESTER'],['viewer','VIEWER',null]]){
  await page.locator('#approvedEmployee').selectOption(accounts[label].id);await page.locator('#projectRole').selectOption(role);
  if(responsibility)await page.locator('#memberResponsibility').selectOption(responsibility);
  const added=responseFor(r=>r.url()===apiBase+'projects/'+projectId+'/members'&&r.request().method()==='POST');await page.getByRole('button',{name:'Add to project',exact:false}).click();assert.equal((await added).status(),201);
  await page.locator('.added-list').getByText('Demo '+label,{exact:true}).waitFor();
 }
 pass('MANAGER, all three MEMBER responsibilities and VIEWER persist in Step 4');
 await page.reload();await page.locator('#approvedEmployee').waitFor();await page.locator('.added-list').getByText('Demo viewer',{exact:true}).waitFor();await noNewWorkspace('Restored Step 4');assert.equal(creates,1);pass('Step 4 refresh resumes the same saved setup without workspace activation or duplicate creation');
 await page.getByRole('button',{name:'Back',exact:true}).click();await next();await page.locator('#approvedEmployee').waitFor();assert.equal(creates,1);await next();await page.getByText('Choose additional tools',{exact:true}).waitFor();await noNewWorkspace('Step 5');assert.equal(await page.locator('.module-checkbox:enabled').count(),2);await page.getByLabel('Enable List view',{exact:true}).check();await page.getByLabel('Enable Board view',{exact:true}).check();await next();await noNewWorkspace('Step 6');pass('All six wizard stages defer the new Owner sidebar until completion');
 await page.getByRole('button',{name:'Open project',exact:true}).click();await page.waitForURL('**/projects/'+projectId+'/overview');await page.getByRole('heading',{name:'Demo Integration '+suffix,exact:true}).waitFor();
 await page.locator('.ws-current-project[data-active-project-id="'+projectId+'"]').waitFor();assert.equal(creates,1);await sidebar().getByRole('link',{name:'Planning',exact:true}).click();await page.getByRole('navigation',{name:'Work item views'}).getByRole('link',{name:'List',exact:true}).waitFor();await page.getByRole('navigation',{name:'Work item views'}).getByRole('link',{name:'Board',exact:true}).waitFor();
 await sidebar().getByRole('region',{name:'Work',exact:true}).waitFor();
 await sidebar().getByRole('region',{name:'Project',exact:true}).waitFor();
 await sidebar().getByRole('link',{name:'Workflow Configuration',exact:true}).waitFor();assert.equal(await sidebar().getByText(/page not implemented/i).count(),0);
 pass('Completing Step 6 activates the Owner sidebar, correct groups and functional management destinations');
 if(!chooserOnly){
 // Every management page uses the current fresh-image backend, never a successful mock.
 await sidebar().getByRole('link',{name:'Team & Access',exact:true}).click();await page.getByRole('heading',{name:'Team & Access',exact:true}).waitFor();await page.locator('td').getByText('Demo viewer',{exact:true}).waitFor();assert.equal(await page.getByRole('columnheader',{name:'Email',exact:true}).count(),0);
 await page.locator('summary').filter({hasText:'Add a participant'}).click();await page.locator('#eligibleSearch').fill('Demo extra');await page.getByRole('button',{name:'Search eligible users',exact:true}).click();await page.locator('#approvedEmployee option[value="'+accounts.extra.id+'"]').waitFor({state:'attached'});await page.locator('#approvedEmployee').selectOption(accounts.extra.id);await page.locator('#memberResponsibility').selectOption('QA_TESTER');
 const teamAdded=responseFor(r=>r.url()===apiBase+'projects/'+projectId+'/members'&&r.request().method()==='POST');await page.getByRole('button',{name:'Add to project',exact:false}).click();assert.equal((await teamAdded).status(),201);await page.locator('td').getByText('Demo extra',{exact:true}).waitFor();pass('Team page lists safe persisted members and adds an eligible participant through real APIs');
 // Populate a second page using synthetic local users and real membership writes.
 for(let i=0;i<20;i++){
  const rr=await backend('auth/register',{firstName:'Paged',lastName:String(i),email:`paged-${suffix}-${i}@example.invalid`,phoneNumber:'+254712345678',password:crypto.randomBytes(24).toString('base64url')});assert.equal(rr.status,201);const user=await rr.json();assert.match(user.id,/^[0-9a-f-]{36}$/i);
  docker('exec',db,'psql','-X','-U','auth_test','-d','auth_test','-v','ON_ERROR_STOP=1','-c',`UPDATE users SET status='ACTIVE' WHERE id='${user.id}'`);
  assert.equal((await backend('projects/'+projectId+'/members',{userId:user.id,role:'VIEWER'},session.AccessToken)).status,201);
 }
 await page.reload();await page.getByRole('button',{name:'Next members',exact:true}).click();await page.getByText(/Page 2 ·/).waitFor();await page.getByRole('button',{name:'Previous members',exact:true}).click();await page.getByText(/Page 1 ·/).waitFor();pass('Team members are paginated by PostgreSQL, including a real second page');
 await sidebar().getByRole('link',{name:'Workflow Configuration',exact:true}).click();await page.getByLabel('Enable LIST',{exact:true}).waitFor();
 for(const type of ['TASK','BUG','EPIC','STORY']){assert.equal(await page.getByLabel('Enable '+type,{exact:true}).isChecked(),true);await page.getByLabel('Enable '+type,{exact:true}).uncheck();}
 await page.getByText('New work creation is disabled.',{exact:false}).waitFor();let configured=responseFor(r=>r.url().endsWith('/configuration')&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save configuration',exact:true}).click();assert.equal((await configured).status(),200);await page.getByText('Project configuration saved.',{exact:true}).waitFor();
 assert.equal((await backend('projects/'+projectId+'/work-items',{type:'TASK',title:'Disabled creation'},session.AccessToken)).status,409);
 for(const type of ['TASK','BUG','EPIC','STORY'])await page.getByLabel('Enable '+type,{exact:true}).check();configured=responseFor(r=>r.url().endsWith('/configuration')&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save configuration',exact:true}).click();assert.equal((await configured).status(),200);pass('Wizard selections persist; Configuration disables all new creation and safely re-enables types');
 await sidebar().getByRole('link',{name:'Project Settings',exact:true}).click();await page.locator('#settingsName').waitFor();
 await page.locator('#settingsDescription').fill('Updated project brief');await page.locator('#settingsRequirements').fill('Updated requirements');await page.locator('#settingsScope').fill('Updated scope');await page.locator('#settingsDeliverables').fill('Updated deliverables');await page.locator('#settingsSuccess').fill('Updated success criteria');await page.locator('#settingsStart').fill('2026-12-02');await page.locator('#settingsDue').fill('');
 const detailSaved=responseFor(r=>r.url()===apiBase+'projects/'+projectId&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save project details',exact:true}).click();const savedDetails=await detailSaved;assert.equal(savedDetails.status(),200);const updated=await savedDetails.json();assert.equal(updated.scope,'Updated scope');assert.equal(updated.successCriteria,'Updated success criteria');assert.equal(updated.dueDate??null,null);const verifyClear=await backend('projects/'+projectId,undefined,session.AccessToken);assert.equal(verifyClear.status,200);assert.equal((await verifyClear.json()).dueDate??null,null);assert.equal(updated.name,'Demo Integration '+suffix);pass('Settings persists all editable fields and explicitly clears a date without changing protected fields');
 await page.locator('#settingsDue').fill('2026-12-01');await page.getByRole('button',{name:'Save project details',exact:true}).click();await page.getByText('Start date must not be after the target completion date.',{exact:true}).waitFor();await page.locator('#settingsDue').fill('');pass('Settings rejects invalid date ranges without a successful write');
 await sidebar().getByRole('link',{name:'Milestones / Delivery',exact:true}).click();await page.locator('summary').filter({hasText:'Create milestone'}).click();await page.locator('#milestoneTitle').fill('Demo milestone');await page.locator('#milestoneDue').fill('2026-12-10');
 const mileCreated=responseFor(r=>r.url()===apiBase+'projects/'+projectId+'/milestones'&&r.request().method()==='POST');await page.getByRole('button',{name:'Create milestone',exact:true}).click();const mr=await mileCreated;assert.equal(mr.status(),201);const milestoneId=(await mr.json()).id;await page.locator('tr').filter({hasText:'Demo milestone'}).waitFor();
 await page.locator('tr').filter({hasText:'Demo milestone'}).getByRole('button',{name:'Edit milestone',exact:true}).click();await page.locator('#milestoneTitle').fill('Edited milestone');const mileEdited=responseFor(r=>r.url().endsWith('/milestones/'+milestoneId)&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save milestone',exact:true}).click();assert.equal((await mileEdited).status(),200);await page.locator('tr').filter({hasText:'Edited milestone'}).waitFor();
 const mileAchieved=responseFor(r=>r.url().endsWith('/milestones/'+milestoneId)&&r.request().method()==='PATCH');await page.locator('tr').filter({hasText:'Edited milestone'}).getByRole('button',{name:'Mark achieved',exact:true}).click();assert.equal((await mileAchieved).status(),200);await page.locator('tr').filter({hasText:'Edited milestone'}).getByText('ACHIEVED',{exact:true}).waitFor();assert.equal(await page.locator('tr').filter({hasText:'Edited milestone'}).getByRole('button').count(),0);pass('Milestones create/edit/achieve use real endpoints and terminal completion removes mutation controls');
 for(let i=0;i<20;i++)assert.equal((await backend('projects/'+projectId+'/milestones',{title:'Paged milestone '+i,dueDate:'2026-12-15'},session.AccessToken)).status,201);
 await page.reload();await page.getByRole('button',{name:'Next milestones',exact:true}).click();await page.getByText(/Page 2 ·/).waitFor();await page.getByRole('button',{name:'Previous milestones',exact:true}).click();await page.getByText(/Page 1 ·/).waitFor();pass('Milestone pagination uses the backend page and totalElements contract');
 // Seed genuine backend Work Items/Bugs to exercise existing read/detail integration.
 const work=await backend('projects/'+projectId+'/work-items',{type:'TASK',title:'Demo persisted task',priority:'MEDIUM'},session.AccessToken);assert.equal(work.status,201);const item=await work.json();
 const bug=await backend('projects/'+projectId+'/bugs',{title:'Demo persisted bug',severity:'LOW',affectedArea:'Demo',reproductionSteps:'Open the local demo',expectedResult:'Expected',actualResult:'Actual'},session.AccessToken);assert.equal(bug.status,201);
 await sidebar().getByRole('link',{name:'Planning',exact:true}).click();await page.getByRole('navigation',{name:'Work item views'}).getByRole('link',{name:'Board',exact:true}).click();await page.getByLabel('Move Demo persisted task',{exact:true}).waitFor();
 const boardMove=responseFor(r=>r.url().endsWith('/work-items/'+item.id)&&r.request().method()==='PATCH');await page.getByLabel('Move Demo persisted task',{exact:true}).selectOption('IN_PROGRESS');const moved=await boardMove;assert.equal(moved.status(),200);assert.equal((await moved.json()).status,'IN_PROGRESS');
 await page.getByRole('navigation',{name:'Work item views'}).getByRole('link',{name:'List',exact:true}).click();await page.getByRole('row').filter({hasText:'Demo persisted task'}).getByText('IN_PROGRESS',{exact:true}).waitFor();pass('Board and List use Planning data; Board performs a backend-authorized valid transition');
 await sidebar().getByRole('link',{name:'Planning',exact:true}).click();await page.getByText('Demo persisted task',{exact:true}).waitFor();await page.getByText('Demo persisted task',{exact:true}).click();await page.waitForURL('**/work-items/'+item.id);await page.getByRole('button',{name:'Back to Work Items',exact:true}).first().click();await page.waitForURL('**/planning');
 // Exercise the preserved M3 create/edit/subtask/link clients, not only list reads.
 await page.getByRole('button',{name:'Create work',exact:true}).click();await page.getByText('Create Task',{exact:true}).click();await page.locator('.mud-dialog').getByLabel('Title',{exact:true}).fill('UI created task');
 const uiWorkCreated=responseFor(r=>r.url()===apiBase+'projects/'+projectId+'/work-items'&&r.request().method()==='POST');await page.locator('.mud-dialog').getByRole('button',{name:'Create Work Item',exact:true}).click();const uiWorkResponse=await uiWorkCreated;assert.equal(uiWorkResponse.status(),201);const uiTaskId=(await uiWorkResponse.json()).id;await page.locator('.mud-dialog').waitFor({state:'hidden'});
 await page.getByText('UI created task',{exact:true}).click();await page.waitForURL('**/work-items/'+uiTaskId);await page.getByLabel('Title',{exact:true}).fill('Updated UI task');const uiWorkEdited=responseFor(r=>r.url().endsWith('/work-items/'+uiTaskId)&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save Changes',exact:true}).click();assert.equal((await uiWorkEdited).status(),200);pass('Work Item create and edit use Phoebe’s actual HTTP DTOs');
 await page.getByLabel('Subtask Title',{exact:true}).fill('UI child task');await page.getByLabel('Subtask Title',{exact:true}).press('Tab');const childCreated=responseFor(r=>r.url().endsWith('/'+uiTaskId+'/subtasks')&&r.request().method()==='POST');await page.getByRole('button',{name:'Add',exact:true}).click();const childResponse=await childCreated;assert.equal(childResponse.status(),201);const childId=(await childResponse.json()).id;await page.getByText('UI child task',{exact:true}).waitFor();await page.getByText('UI child task',{exact:true}).click();await page.waitForURL('**/work-items/'+childId);assert.equal(await page.getByLabel('Subtask Title',{exact:true}).count(),0);pass('Subtask creation/navigation works and a nested subtask action is not offered');
 await page.goto(uiBase+'/projects/'+projectId+'/work-items/'+uiTaskId);await page.getByLabel('Target Work Item',{exact:true}).click();await page.getByRole('option',{name:/Demo persisted task/}).click();const linkCreated=responseFor(r=>r.url().endsWith('/'+uiTaskId+'/links')&&r.request().method()==='POST');await page.getByRole('button',{name:'Link',exact:true}).click();assert.equal((await linkCreated).status(),201);pass('Relationship creation uses a supported backend link type');
 await page.getByRole('link',{name:'Bugs',exact:true}).click();await page.getByText('Demo persisted bug',{exact:true}).waitFor();pass('Real Planning list, Work Item detail and Bugs queue load existing backend records');
 await page.getByRole('button',{name:'Report Bug',exact:true}).click();const bugDialog=page.locator('.mud-dialog');await bugDialog.getByLabel('Bug Title',{exact:true}).fill('UI lifecycle bug');await bugDialog.getByLabel('Affected Area',{exact:true}).fill('Demo');await bugDialog.getByLabel('Reproduction Steps',{exact:true}).fill('Use local fixture');await bugDialog.getByLabel('Expected Result',{exact:true}).fill('Expected');await bugDialog.getByLabel('Actual Result',{exact:true}).fill('Actual');
 const uiBugCreated=responseFor(r=>r.url()===apiBase+'projects/'+projectId+'/bugs'&&r.request().method()==='POST');await bugDialog.getByRole('button',{name:'Report Bug',exact:true}).click();const uiBugResponse=await uiBugCreated;assert.equal(uiBugResponse.status(),201);const uiBugId=(await uiBugResponse.json()).id;await bugDialog.waitFor({state:'hidden'});await page.getByText('UI lifecycle bug',{exact:true}).click();await page.waitForURL('**/bugs/'+uiBugId);
 const triaged=responseFor(r=>r.url().endsWith('/'+uiBugId+'/triage')&&r.request().method()==='POST');await page.getByRole('button',{name:'Submit Triage',exact:true}).click();assert.equal((await triaged).status(),200);
 // Assign via the real endpoint; action buttons below are exercised through the real UI.
 assert.equal((await backend('projects/'+projectId+'/bugs/'+uiBugId+'/assignee',{assigneeId:accounts.member.id},session.AccessToken,'PATCH')).status,200);
 assert.equal((await backend('projects/'+projectId+'/bugs/'+uiBugId+'/verifier',{verifierId:accounts.member.id},session.AccessToken,'PATCH')).status,400);
 assert.equal((await backend('projects/'+projectId+'/bugs/'+uiBugId+'/verifier',{verifierId:accounts.qa.id},session.AccessToken,'PATCH')).status,200);pass('Bug reporting/triage work and backend rejects a fixer as their own verifier');
 await logout();await signIn(accounts.member);const devSession=await snapshot();const devCreated=await backend('projects/'+projectId+'/work-items',{type:'TASK',title:'Developer personal task'},devSession.AccessToken);assert.equal(devCreated.status,201);assert.equal((await devCreated.json()).assigneeId,accounts.member.id);
 await page.goto(uiBase+'/projects/'+projectId+'/development-overview');await metric('Assigned work','1');await sidebar().getByRole('link',{name:'My Assigned Work',exact:true}).click();await page.getByRole('link',{name:'Developer personal task',exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'Demo persisted task',exact:true}).count(),0);
 await personalQueue('development-overview','Bugs to fix');await page.getByRole('link',{name:'UI lifecycle bug',exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'Demo persisted bug',exact:true}).count(),0);pass('Developer dashboard and personal work/fix queues use only current-user database matches');
 await page.goto(uiBase+'/projects/'+projectId+'/bugs/'+uiBugId);const started=responseFor(r=>r.url().endsWith('/'+uiBugId+'/start')&&r.request().method()==='POST');await page.getByRole('button',{name:'Start Work',exact:true}).click();assert.equal((await started).status(),200);await page.getByLabel('Fix Summary',{exact:true}).fill('Fixed in local fixture');await page.getByLabel('Fix Summary',{exact:true}).press('Tab');const submitted=responseFor(r=>r.url().endsWith('/'+uiBugId+'/submit-fix')&&r.request().method()==='POST');await page.getByRole('button',{name:'Submit Fix',exact:true}).click();assert.equal((await submitted).status(),200);assert.equal(await page.getByRole('button',{name:'Submit Verification',exact:true}).count(),0);pass('Only assigned fixer starts/submits a fix and cannot verify their own fix');
 await logout();await signIn(accounts.qa);await page.goto(uiBase+'/projects/'+projectId+'/testing-overview');await metric('Fixes to verify','1');await personalQueue('testing-overview','Fixes to verify');await page.getByRole('link',{name:'UI lifecycle bug',exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'Demo persisted bug',exact:true}).count(),0);pass('QA workspace loads only fixes designated to the authenticated verifier');
 await page.goto(uiBase+'/projects/'+projectId+'/bugs/'+uiBugId);const verified=responseFor(r=>r.url().endsWith('/'+uiBugId+'/verification')&&r.request().method()==='POST');await page.getByRole('button',{name:'Submit Verification',exact:true}).click();const verificationResponse=await verified;assert.equal(verificationResponse.status(),200);assert.equal((await verificationResponse.json()).status,'CLOSED');await page.getByText('Verification Attempts (1)',{exact:true}).waitFor();pass('Designated QA verifies with optional notes; bug closes and verification history renders');
 await logout();await signIn(accounts.creator);await page.goto(uiBase+'/projects/'+projectId+'/bugs');
 await page.reload();await page.getByText('Demo persisted bug',{exact:true}).waitFor();await page.locator('.ws-current-project[data-active-project-id="'+projectId+'"]').waitFor();pass('Browser refresh restores project context from the backend');
 }
 // Creating another project must preserve both persisted projects without showing stale navigation.
 await openProjects();await page.getByRole('link',{name:'New project',exact:true}).click();await noNewWorkspace('Second project Step 1');
 await page.locator('#projectName').fill('Second persisted project');await page.locator('#projectGoal').fill('');await next();await next();
 const secondCreated=responseFor(r=>r.url()===apiBase+'projects'&&r.request().method()==='POST');await next();const secondResponse=await secondCreated;assert.equal(secondResponse.status(),201);const secondId=(await secondResponse.json()).id;await page.locator('#approvedEmployee').waitFor();await noNewWorkspace('Second project Step 4');
 await page.getByRole('button',{name:'Cancel',exact:true}).click();await page.waitForURL('**/home');await page.locator('tr').filter({hasText:'Second persisted project'}).getByRole('button',{name:/Second persisted project/}).click();await page.locator('#approvedEmployee').waitFor();await noNewWorkspace('Resumed second project');assert.equal(creates,2);
 await next();await next();await page.getByRole('button',{name:'Open project',exact:true}).click();await page.waitForURL('**/'+secondId+'/overview');await page.locator('.ws-current-project[data-active-project-id="'+secondId+'"]').waitFor();pass('Cancellation/re-entry resumes the same second project without losing the original project or duplicating creation');
 // Verify the actual DOM, server membership, effective actions and scoped records on both sides.
 const chooserToken=(await snapshot()).AccessToken;
 const originalName='Demo Integration '+suffix;
 const projectButton=id=>page.locator('.ws-project-open[data-project-id="'+id+'"]');
 async function choose(id,name){
  await openProjects();const button=projectButton(id);await button.waitFor();
  assert.equal(await button.locator('.ws-project-avatar').getAttribute('aria-hidden'),'true');
  assert.equal(await page.getByRole('button',{name,exact:true}).count(),1,'Project name alone is the accessible button name');
  await button.click();await page.waitForURL('**/'+id+'/overview');await page.locator('.ws-current-project[data-active-project-id="'+id+'"]').waitFor();
  assert.equal(await sidebar().locator('.ws-current-project').count(),1);
  const permissions=await backend('projects/'+id+'/permissions/me',undefined,chooserToken);assert.equal(permissions.status,200);const perm=await permissions.json();assert.equal(perm.role,'MANAGER');assert.equal(perm.isOwner,true);
  const details=await backend('projects/'+id,undefined,chooserToken);assert.equal((await details.json()).ownerUserId,accounts.creator.id);
  const links=await sidebar().locator('.ws-nav-child').evaluateAll(xs=>xs.map(x=>x.getAttribute('href')));assert(links.every(x=>x.startsWith('/projects/'+id+'/')));
 }
 const firstMarker='Original-only task '+suffix,secondMarker='Second-only task '+suffix;
 for(const [id,title]of [[projectId,firstMarker],[secondId,secondMarker]])assert.equal((await backend('projects/'+id+'/work-items',{type:'TASK',title},chooserToken)).status,201);
 const memberLogin=await backend('auth/login',{email:accounts.member.email,password:accounts.member.password});assert.equal(memberLogin.status,200);const memberToken=(await memberLogin.json()).accessToken;
 const memberProjects=await backend('projects?size=100',undefined,memberToken);assert.deepEqual((await memberProjects.json()).content.map(p=>p.id),[projectId]);assert.equal((await backend('projects/'+secondId,undefined,memberToken)).status,404);assert.equal((await backend('auth/logout',{},memberToken)).status,204);
 await choose(projectId,originalName);assert.equal(await sidebar().getByRole('link',{name:'Workflow Configuration',exact:true}).count(),1);
 await sidebar().getByRole('link',{name:'Planning',exact:true}).click();await page.getByRole('row').filter({hasText:firstMarker}).waitFor();assert.equal(await page.getByRole('row').filter({hasText:secondMarker}).count(),0);
 await page.getByRole('button',{name:'Create work',exact:true}).click();await page.getByText('Create Epic',{exact:true}).waitFor();await page.keyboard.press('Escape');
 await choose(secondId,'Second persisted project');await page.getByRole('heading',{name:'Work summary',exact:true}).waitFor();await page.getByText('Total Items: 1',{exact:true}).waitFor();
 await sidebar().getByRole('link',{name:'Planning',exact:true}).click();await page.getByRole('row').filter({hasText:secondMarker}).waitFor();assert.equal(await page.getByRole('row').filter({hasText:firstMarker}).count(),0);
 assert.equal(await page.getByRole('navigation',{name:'Work item views'}).getByRole('link',{name:'Board',exact:true}).count(),0);
 await page.getByRole('button',{name:'Create work',exact:true}).click();await page.getByText('Create Task',{exact:true}).waitFor();assert.equal(await page.getByText('Create Epic',{exact:true}).count(),0);await page.keyboard.press('Escape');
 await choose(projectId,originalName);pass('Round-trip project switching preserves each membership, permissions, dashboard and isolated work records');
 // The smallest extra fixture set that puts the oldest project beyond size=100.
 for(let i=0;i<99;i++)assert.equal((await backend('projects',{name:'Chooser page fixture '+i+' '+suffix},chooserToken)).status,201);
 const page0=await backend('projects?page=0&size=100',undefined,chooserToken),page1=await backend('projects?page=1&size=100',undefined,chooserToken);const first=await page0.json(),later=await page1.json();assert.equal(first.totalElements,101);assert.equal(first.content.length,100);assert(later.content.some(p=>p.id===projectId));assert(!first.content.some(p=>p.id===projectId));
 const loadedPages=[];const listener=r=>{if(r.url().startsWith(apiBase+'projects?')&&r.request().method()==='GET')loadedPages.push(new URL(r.url()).searchParams.get('page'));};page.on('response',listener);
 await openProjects();await projectButton(projectId).waitFor();assert(loadedPages.includes('1'),'Chooser must load the next backend page');page.off('response',listener);
 assert.equal(await page.locator('.ws-project-open').count(),101);await page.getByRole('button',{name:originalName,exact:true}).click();await page.waitForURL('**/'+projectId+'/overview');pass('Chooser exposes and opens a real project from the second PostgreSQL API page');
 if(!chooserOnly){
 for(const [label,heading] of [['manager','Manager Workspace'],['lead','Technical Lead Workspace'],['qa','QA Workspace']]){
  await logout();await signIn(accounts[label]);await page.goto(uiBase+'/projects/'+projectId+'/overview');await page.getByRole('heading',{name:'Demo Integration '+suffix,exact:true}).waitFor();await sidebar().getByRole('region',{name:'Work',exact:true}).waitFor();await sidebar().getByRole('link',{name:'Planning',exact:true}).waitFor();await sidebar().locator('.ws-current-role').getByText(label==='manager'?'Project Manager':label==='lead'?'Technical Lead':'QA Tester',{exact:true}).waitFor();assert.equal(await sidebar().getByText('Ownership transfer',{exact:false}).count(),0);assert.equal(await sidebar().getByText('Archive project',{exact:false}).count(),0);await sidebar().getByRole('link',{name:'Team & Access',exact:true}).click();await page.getByRole('heading',{name:'Team & Access',exact:true}).waitFor();await page.getByRole('button',{name:'Next members',exact:true}).waitFor();
  if(label==='manager'){await page.locator('summary').filter({hasText:'Add a participant'}).click();await page.locator('#projectRole').waitFor();assert.equal(await page.locator('#projectRole option[value="MANAGER"]').count(),0);}else assert.equal(await page.getByRole('button',{name:'Add to project',exact:false}).count(),0);
  await openProjects();await page.getByRole('button',{name:'Demo Integration '+suffix,exact:true}).click();await page.waitForURL('**/'+projectId+'/'+(label==='lead'?'technical-overview':label==='qa'?'testing-overview':'overview'));
  if(label==='lead'){await page.getByRole('heading',{name:'Technical Overview',exact:true}).waitFor();await sidebar().getByRole('link',{name:'Team Workload',exact:true}).click();await page.getByRole('heading',{name:'Team Workload',exact:true,level:1}).waitFor();await page.getByLabel('Show unassigned work only',{exact:true}).check();await page.getByRole('link',{name:'Demo persisted task',exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'Developer personal task',exact:true}).count(),0);}
  pass(label+' receives its own default entry, workspace and correct Team restrictions');
 }
 await logout();await signIn(accounts.member);assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),0);await openProjects();await page.getByRole('button',{name:'Demo Integration '+suffix,exact:true}).waitFor();
 await page.getByRole('button',{name:'Demo Integration '+suffix,exact:true}).click();await page.waitForURL('**/'+projectId+'/development-overview');await page.getByRole('heading',{name:'Development Overview',exact:true}).waitFor();await sidebar().getByRole('region',{name:'Work',exact:true}).waitFor();await sidebar().locator('.ws-current-role').getByText('Developer',{exact:true}).waitFor();pass('DEVELOPER without PROJECT_CREATE has Developer navigation and can open assigned projects');
 await sidebar().getByRole('link',{name:'My Preferences',exact:true}).click();await page.getByLabel('Preference type',{exact:true}).selectOption('TASK');await page.getByLabel('Preference status',{exact:true}).selectOption('TODO');await page.getByLabel('Assigned to me',{exact:true}).check();let filterSaved=responseFor(r=>r.url().endsWith('/preferences/me')&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save my preferences',exact:true}).click();assert.equal((await filterSaved).status(),200);
 await sidebar().getByRole('link',{name:'Planning',exact:true}).click();await page.getByRole('row').filter({hasText:'Developer personal task'}).waitFor();assert.equal(await page.getByRole('row').filter({hasText:'Demo persisted task'}).count(),0);pass('Supported MEMBER display filters are persisted and applied by the backend before pagination');
 await sidebar().getByRole('link',{name:'My Preferences',exact:true}).click();await page.getByLabel('Project landing',{exact:true}).selectOption('BOARD');let preferenceSaved=responseFor(r=>r.url().endsWith('/preferences/me')&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save my preferences',exact:true}).click();assert.equal((await preferenceSaved).status(),200);await page.getByText('Effective view:',{exact:false}).waitFor();
 await openProjects();await page.getByRole('button',{name:'Demo Integration '+suffix,exact:true}).click();await page.waitForURL('**/'+projectId+'/board');pass('MEMBER saves a valid preference and project entry honors the enabled Board landing');
 await page.goto(uiBase+'/projects/'+projectId+'/preferences');await page.getByLabel('Project landing',{exact:true}).selectOption('DEVELOPMENT_OVERVIEW');preferenceSaved=responseFor(r=>r.url().endsWith('/preferences/me')&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save my preferences',exact:true}).click();assert.equal((await preferenceSaved).status(),200);
 await logout();await signIn(accounts.viewer);await page.goto(uiBase+'/projects/'+projectId+'/overview');await page.getByRole('heading',{name:'Demo Integration '+suffix,exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'Planning',exact:true}).count(),0);assert.equal(await page.getByRole('link',{name:'Bugs',exact:true}).count(),0);assert.equal(await page.getByRole('heading',{name:'Work summary',exact:true}).count(),0);await page.getByText('Delivery information has not been published.',{exact:true}).waitFor();await sidebar().getByRole('region',{name:'Project',exact:true}).waitFor();await page.goto(uiBase+'/projects/'+projectId+'/milestones');await page.getByText('No published milestones are available. Internal milestone records and counts are not exposed.',{exact:true}).waitFor();assert.equal(await page.getByRole('table').count(),0);assert.equal(await page.getByText('Edited milestone',{exact:true}).count(),0);pass('Viewer receives safe empty milestone publication data, no internal counts, team or bugs');
 await logout();await signIn(accounts.admin);await page.goto(uiBase+'/projects/'+projectId+'/overview');await page.getByText(/not found|not have access/i).first().waitFor();await adminOnly();pass('ADMIN without project membership cannot open the private project or see an Owner sidebar');
 await page.getByRole('link',{name:'User Management',exact:true}).click();
 await page.locator('tbody tr').first().waitFor();
 for(let index=0;index<10&&await page.locator('tr').filter({hasText:accounts.creator.email}).count()===0;index++){
  const nextAdmin=page.getByRole('button',{name:'Next',exact:true});if(await nextAdmin.isDisabled())break;
  const loaded=responseFor(r=>r.url().startsWith(apiBase+'admin/users?')&&r.request().method()==='GET');await nextAdmin.click();await loaded;await page.locator('tbody tr').first().waitFor();
 }
 await page.locator('tr').filter({hasText:accounts.creator.email}).getByRole('button',{name:'View details',exact:true}).click();
 await page.getByRole('button',{name:'Revoke Project Creation Access',exact:true}).click();
 const revoked=responseFor(r=>r.url().endsWith('/'+accounts.creator.id+'/permissions')&&r.request().method()==='PATCH');
 await page.getByRole('button',{name:'Confirm revoke-project-create',exact:true}).click();const revokedResponse=await revoked;assert.equal(revokedResponse.status(),200);assert(!(await revokedResponse.json()).permissions.includes('PROJECT_CREATE'));await page.locator('.mud-dialog').waitFor({state:'hidden'});
 await logout();await signIn(accounts.creator);assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),0);await page.goto(uiBase+'/projects/'+projectId+'/overview');await page.getByRole('heading',{name:'Demo Integration '+suffix,exact:true}).waitFor();
 const afterRevocation=await snapshot();assert.equal((await backend('projects',{name:'Must not create'},afterRevocation.AccessToken)).status,403);pass('Admin revocation removes creation access without removing existing project ownership');
 await sidebar().getByRole('link',{name:'Project Settings',exact:true}).click();await page.locator('summary').filter({hasText:'Transfer ownership'}).click();await page.locator('#newOwner').selectOption(accounts.manager.id);await page.locator('#confirmTransfer').check();const transferred=responseFor(r=>r.url().endsWith('/ownership-transfer')&&r.request().method()==='POST');await page.getByRole('button',{name:'Confirm ownership transfer',exact:true}).click();assert.equal((await transferred).status(),200);await page.locator('[data-testid="project-owner"]').getByText('Demo manager',{exact:true}).waitFor();assert.equal(await page.locator('#confirmTransfer').count(),0);assert.equal(await page.locator('#confirmArchive').count(),0);pass('Ownership transfer updates current Owner and removes previous Owner-only controls');
 await logout();await signIn(accounts.manager);await page.goto(uiBase+'/projects/'+projectId+'/settings');await page.locator('summary').filter({hasText:'Archive project'}).click();await page.locator('#confirmArchive').check();const archived=responseFor(r=>r.url().endsWith('/archive')&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Confirm archive',exact:true}).click();const ar=await archived;assert.equal(ar.status(),200);assert.equal((await ar.json()).status,'ARCHIVED');await page.getByText('Project archived.',{exact:true}).waitFor();assert.equal(await page.getByRole('button',{name:'Save project details',exact:true}).count(),0);assert.equal(await page.locator('#confirmArchive').count(),0);
 await sidebar().getByRole('link',{name:'Milestones / Delivery',exact:true}).click();await page.getByText('Archived project: milestones are read-only.',{exact:true}).waitFor();assert.equal(await page.getByRole('button',{name:'Create milestone',exact:true}).count(),0);pass('New Owner archives without PROJECT_CREATE; Settings and Milestones become read-only');
 }
 assert.equal(errors.length,0,'Unexpected browser runtime errors');
 console.log(`BROWSER RESULT: ${passed} scenarios passed; disposable real backend, no production data changes.`);
 await context.close();
}catch(error){
 if(page&&!page.isClosed())console.log('Browser diagnostic:',JSON.stringify({path:new URL(page.url()).pathname,buttons:await page.locator('.ws-project-open').allTextContents(),alerts:await page.locator('[role="alert"]').allTextContents()}));
 throw error;
}finally{
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
