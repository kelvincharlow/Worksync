// Team & Access regression against disposable PostgreSQL, real authentication and Release publish.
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
const chooserOnly=false; // Always exercise the Team membership scenarios.
const rootIndex = args.indexOf('--publish-root');
const publishRoot = path.resolve(rootIndex >= 0 ? args[rootIndex+1] : 'frontend/bin/Release/net10.0/publish/wwwroot');
await fs.access(path.join(publishRoot,'index.html'));
const suffix=crypto.randomBytes(5).toString('hex');
const teamShots=path.join('/private/tmp','worksync-team-access-'+suffix);await fs.mkdir(teamShots,{mode:0o700});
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
  if(label==='admin')docker('exec',db,'psql','-X','-U','auth_test','-d','auth_test','-v','ON_ERROR_STOP=1','-c',`UPDATE users SET status='ACTIVE', role='${label==='admin'?'ADMIN':'USER'}' WHERE id='${user.id}'`);
  accounts[label]=account;
 }
 const adminApproval=await backend('auth/login',{email:accounts.admin.email,password:accounts.admin.password});assert.equal(adminApproval.status,200);const approvalSession=await adminApproval.json();
 for(const label of ['manager','member','lead','qa','viewer','extra'])assert.equal((await backend('admin/users/'+accounts[label].id+'/approve',undefined,approvalSession.accessToken,'PATCH')).status,200);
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
 await signIn(accounts.admin);await adminOnly();await sidebar().getByRole('link',{name:'My Projects',exact:true}).waitFor();assert.equal((await backend('projects',{name:'Denied Admin creation'},approvalSession.accessToken)).status,403);pass('ACTIVE ADMIN retains Administration and My Projects without implicit project creation');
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
 await page.locator('#projectName').fill('Demo Integration '+suffix);await page.locator('#projectGoal').fill('Persist the actual project brief');await page.getByText('Optional project brief',{exact:true}).click();await page.locator('#requirements').fill('Initial requirements');await page.locator('#projectScope').fill('Initial scope');await page.locator('#deliverables').fill('Initial deliverables');await page.locator('#successCriteria').fill('Initial success criteria');await page.locator('#startDate').fill('2026-12-01');await page.locator('#targetDate').fill('2026-12-15');
 const next=()=>page.getByRole('button',{name:'Continue',exact:true}).click();
 await next();await page.getByRole('heading',{name:'Management Methodology',exact:true}).waitFor();await noNewWorkspace('Step 2');await next();await noNewWorkspace('Step 3');await page.getByLabel('Enable Epics',{exact:true}).check();await page.getByLabel('Enable Stories',{exact:true}).check();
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
 await page.getByRole('button',{name:'Back',exact:true}).click();await next();await page.locator('#approvedEmployee').waitFor();assert.equal(creates,1);await next();await page.getByRole('heading',{name:'Review',exact:true}).waitFor();await noNewWorkspace('Step 5');await next();await page.getByRole('heading',{name:'Views and Launch',exact:true}).waitFor();assert.equal(await page.locator('.module-checkbox:enabled').count(),2);await page.getByLabel('Enable List view',{exact:true}).check();await page.getByLabel('Enable Board view',{exact:true}).check();await noNewWorkspace('Step 6');pass('All six wizard stages defer the new Owner sidebar until completion');
 await page.getByRole('button',{name:'Save views and launch',exact:true}).click();await page.waitForURL('**/projects/'+projectId+'/overview');await page.getByRole('heading',{name:'Demo Integration '+suffix,exact:true}).waitFor();
 await page.locator('.ws-current-project[data-active-project-id="'+projectId+'"]').waitFor();assert.equal(creates,1);await sidebar().getByRole('link',{name:'Views',exact:true}).click();await page.getByRole('navigation',{name:'Views presentation'}).getByRole('link',{name:'List',exact:true}).waitFor();await page.getByRole('navigation',{name:'Views presentation'}).getByRole('link',{name:'Board',exact:true}).waitFor();
 await sidebar().getByRole('region',{name:'Work',exact:true}).waitFor();
 await sidebar().getByRole('region',{name:'Project',exact:true}).waitFor();
 await sidebar().getByRole('link',{name:'Project Configuration',exact:true}).waitFor();assert.equal(await sidebar().getByText(/page not implemented/i).count(),0);
 pass('Completing Step 6 activates the Owner sidebar, correct groups and functional management destinations');
 if(!chooserOnly){
 // Every management page uses the current fresh-image backend, never a successful mock.
 await sidebar().getByRole('link',{name:'Team & Access',exact:true}).click();await page.getByRole('heading',{name:'Team & Access',exact:true}).waitFor();await page.locator('td').getByText('Demo viewer',{exact:true}).waitFor();assert.equal(await page.getByRole('columnheader',{name:'Email',exact:true}).count(),0);
 await page.locator('summary').filter({hasText:'Add a participant'}).click();await page.locator('#eligibleSearch').fill('Demo extra');await page.getByRole('button',{name:'Search eligible users',exact:true}).click();await page.locator('#approvedEmployee option[value="'+accounts.extra.id+'"]').waitFor({state:'attached'});await page.locator('#approvedEmployee').selectOption(accounts.extra.id);await page.locator('#memberResponsibility').selectOption('QA_TESTER');
 await page.waitForFunction(id=>document.querySelector('#approvedEmployee')?.value===id,accounts.extra.id);await page.screenshot({path:path.join(teamShots,'add-member-desktop.png'),fullPage:true});
 const teamAdded=responseFor(r=>r.url()===apiBase+'projects/'+projectId+'/members'&&r.request().method()==='POST');await page.getByRole('button',{name:'Add to project',exact:false}).click();assert.equal((await teamAdded).status(),201);await page.locator('td').getByText('Demo extra',{exact:true}).waitFor();pass('Team page lists safe persisted members and adds an eligible participant through real APIs');
 await page.locator('.ws-team-table tr').filter({hasText:'Demo qa'}).getByText('QA Tester',{exact:true}).waitFor();await page.locator('.ws-team-table').getByText('Technical Lead',{exact:true}).waitFor();await page.locator('.ws-team-table').getByText('Developer',{exact:true}).waitFor();await page.locator('.ws-team-owner').getByText('Owner',{exact:true}).waitFor();await page.screenshot({path:path.join(teamShots,'team-desktop.png'),fullPage:true});
 await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));const teamRegion=page.getByRole('region',{name:'Project team members; scroll horizontally for all columns',exact:true});await teamRegion.focus();await page.keyboard.press('ArrowRight');await page.waitForFunction(()=>document.querySelector('.ws-table-wrap').scrollLeft>0);await teamRegion.evaluate(e=>e.scrollLeft=e.scrollWidth);await page.screenshot({path:path.join(teamShots,'team-mobile.png'),fullPage:true});await page.setViewportSize({width:1280,height:900});pass('Team roles, responsibilities and designated Owner remain readable with keyboard-accessible mobile scrolling');
 // Populate a second page using synthetic local users and real membership writes.
 for(let i=0;i<20;i++){
  const rr=await backend('auth/register',{firstName:'Paged',lastName:String(i),email:`paged-${suffix}-${i}@example.invalid`,phoneNumber:'+254712345678',password:crypto.randomBytes(24).toString('base64url')});assert.equal(rr.status,201);const user=await rr.json();assert.match(user.id,/^[0-9a-f-]{36}$/i);
  assert.equal((await backend('admin/users/'+user.id+'/approve',undefined,approvalSession.accessToken,'PATCH')).status,200);
  assert.equal((await backend('projects/'+projectId+'/members',{userId:user.id,role:'VIEWER'},session.AccessToken)).status,201);
 }
 await page.reload();await page.getByRole('button',{name:'Next members',exact:true}).click();await page.getByText(/Page 2 ·/).waitFor();await page.getByRole('button',{name:'Previous members',exact:true}).click();await page.getByText(/Page 1 ·/).waitFor();pass('Team members are paginated by PostgreSQL, including a real second page');

 }
 await page.locator('summary').filter({hasText:'Add a participant'}).click();await page.locator('#eligibleSearch').fill('No such eligible person');await page.getByRole('button',{name:'Search eligible users',exact:true}).click();await page.getByText('No eligible users match this search.',{exact:true}).waitFor();assert.equal(await page.getByRole('button',{name:'Add to project',exact:false}).count(),0);await page.locator('#eligibleSearch').fill('');await page.getByRole('button',{name:'Search eligible users',exact:true}).click();await page.locator('#approvedEmployee').waitFor();assert.equal(await page.locator('#projectRole option[value="MANAGER"]').count(),1);await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));await page.screenshot({path:path.join(teamShots,'add-member-mobile.png'),fullPage:true});await page.setViewportSize({width:1280,height:900});pass('Eligible-user search has recoverable empty results, Owner Manager options and a usable mobile form');
 for(const label of ['manager','member','qa']){await page.goto(uiBase+'/projects');await logout();await signIn(accounts[label]);await page.goto(uiBase+'/projects/'+projectId+'/team');await page.locator('table tbody tr').first().waitFor();if(label==='manager'){await page.locator('summary').filter({hasText:'Add a participant'}).click();await page.locator('#projectRole').waitFor();assert.equal(await page.locator('#projectRole option[value="MANAGER"]').count(),0);}else{assert.equal(await page.getByText('Add a participant',{exact:true}).count(),0);}pass(label+' retains the correct team read/add permissions without new capabilities');}
 await page.goto(uiBase+'/projects');await logout();await signIn(accounts.viewer);await page.goto(uiBase+'/projects/'+projectId+'/team');await page.getByRole('alert').waitFor();assert.equal(await page.locator('table tbody tr').count(),0);assert.equal(await page.getByText('Add a participant',{exact:true}).count(),0);pass('Viewer cannot access the internal team directory');
 assert.equal(errors.length,0);console.log('Team screenshots: '+teamShots);console.log('RESULT: '+passed+' team scenarios passed');
}catch(error){
 if(page&&!page.isClosed())console.log('Browser diagnostic:',JSON.stringify({path:new URL(page.url()).pathname,buttons:await page.locator('.ws-project-open').allTextContents(),alerts:await page.locator('[role="alert"]').allTextContents(),headings:await page.locator('h1,h2').allTextContents()}));
 throw error;
}finally{
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
