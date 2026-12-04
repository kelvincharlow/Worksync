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
 const title='Return context task';const task=await backend('projects/'+projectId+'/work-items',{type:'TASK',title,assigneeId:accounts.creator.id},ownerToken);assert.equal(task.status,201);const taskId=(await task.json()).id;
 for(let i=0;i<20;i++)assert.equal((await backend('projects/'+projectId+'/work-items',{type:'TASK',title:'Paged work '+i,assigneeId:accounts.creator.id},ownerToken)).status,201);
 const bug=await backend('projects/'+projectId+'/bugs',{title:'Keyboard bug',severity:'LOW',affectedArea:'UI',reproductionSteps:'Synthetic fixture',expectedResult:'Expected',actualResult:'Actual'},ownerToken);assert.equal(bug.status,201);const bugId=(await bug.json()).id;
 const html=await (await fetch(uiBase)).text();assert.match(html,/<div id="app">/);assert.match(html,/<div class="app-loading" role="status"/);
 await signIn(accounts.creator);assert.equal(await page.locator('#app').getAttribute('role'),null);assert.equal(await page.getByRole('status',{name:'Loading WorkSync',exact:true}).count(),0);
 pass('Only the initial loading child is a live region; mounted application root is neutral');
 await page.goto(uiBase+'/projects/'+projectId+'/team');await page.locator('table tbody tr').first().waitFor();
 const team=()=>page.getByRole('region',{name:'Project team members; scroll horizontally for all columns',exact:true});
 await team().getByRole('columnheader',{name:'Owner',exact:true}).waitFor();await team().getByRole('cell',{name:'Demo creator',exact:true}).waitFor();
 const shots='/private/tmp/worksync-v2-usability-ui-'+suffix;await fs.mkdir(shots,{mode:0o700});await page.screenshot({path:path.join(shots,'desktop-team.png'),fullPage:true});
 await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);
 await team().focus();const before=await team().evaluate(e=>e.scrollLeft);await page.keyboard.press('ArrowRight');await page.waitForFunction(()=>document.querySelector('[aria-label="Project team members; scroll horizontally for all columns"]').scrollLeft>0);
 assert((await team().evaluate(e=>e.scrollLeft))>before);await team().evaluate(e=>e.scrollLeft=e.scrollWidth);
 const visible=await team().evaluate(e=>{const owner=e.querySelector('th:last-child').getBoundingClientRect(),box=e.getBoundingClientRect();return owner.right<=box.right+1&&owner.left>=box.left;});assert(visible,'Owner column must remain reachable');
 await page.screenshot({path:path.join(shots,'mobile-team-owner-column.png'),fullPage:true});await team().evaluate(e=>e.scrollLeft=0);assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
 await page.setViewportSize({width:1280,height:900});pass('Team names, project roles, responsibilities and Owner column are accessible on desktop and through keyboard scrolling on mobile');
 // The oldest task is on page two for both all-project and assigned-to-me queries.
 for(const [screen,scope,expected] of [['planning','all','planning'],['views','all','list'],['views','mine','list'],['list','all','list'],['board','mine','board'],['my-work',null,'my-work']]){
  const suffixQuery=scope?'scope='+scope+'&type=TASK&status=TODO&page=1':'page=1';
  const origin=uiBase+'/projects/'+projectId+'/'+screen+'?'+suffixQuery;
  const viewing=['views','list','board'].includes(screen);
  await page.goto(origin);
  if(viewing){
   await page.getByText(title,{exact:true}).and(page.locator('.ws-tracking-title')).waitFor();
   assert.equal(await page.getByRole('link',{name:title,exact:true}).count(),0,'Views titles must remain non-clickable');
   assert.equal(await page.getByRole('columnheader',{name:'Actions',exact:true}).count(),0);
   // Preserve supported historical detail return links without inventing a Views Open action.
   const returnPath='/projects/'+projectId+'/'+expected+new URL(page.url()).search;
   await page.goto(uiBase+'/projects/'+projectId+'/work-items/'+taskId+'?returnTo='+encodeURIComponent(returnPath));
  }else{
   const link=page.getByRole('link',{name:title,exact:true});await link.waitFor();assert.equal(await link.evaluate(e=>e.tagName),'A');
   await link.focus();await page.keyboard.press('Enter');
  }
  await page.waitForURL(u=>u.pathname.endsWith('/work-items/'+taskId));await page.getByLabel('Title',{exact:true}).waitFor();
  const returnTo=new URL(page.url()).searchParams.get('returnTo');assert(returnTo?.startsWith('/projects/'+projectId+'/'+expected+'?'));
  if(screen==='planning'){
   await page.goBack();await page.waitForURL(origin);await page.getByRole('link',{name:title,exact:true}).waitFor();await page.getByRole('link',{name:title,exact:true}).click();await page.waitForURL(u=>u.pathname.endsWith('/work-items/'+taskId));
  }
  await page.reload();await page.getByLabel('Title',{exact:true}).waitFor();await page.getByRole('button',{name:/^Back to /}).click();
  await page.waitForURL(u=>u.pathname==='/projects/'+projectId+'/'+expected&&u.searchParams.get('page')==='1');
  if(viewing)await page.getByText(title,{exact:true}).and(page.locator('.ws-tracking-title')).waitFor();else await page.getByRole('link',{name:title,exact:true}).waitFor();
  if(scope){const u=new URL(page.url());assert.equal(u.searchParams.get('scope'),scope);assert.equal(u.searchParams.get('type'),'TASK');assert.equal(u.searchParams.get('status'),'TODO');}
  pass(screen+' '+(scope??'assigned')+' preserves presentation, scope, filters and page through supported detail return links and refresh');
 }
 await page.goto(uiBase+'/projects/'+projectId+'/bugs');const bugLink=page.getByRole('link',{name:'Keyboard bug',exact:true});await bugLink.focus();await page.keyboard.press('Enter');await page.waitForURL(u=>u.pathname.endsWith('/bugs/'+bugId));await page.getByText('Keyboard bug',{exact:true}).first().waitFor();
 pass('Bug titles are native keyboard-operable detail links in the current project');
 const otherBug=await backend('projects/'+projectId+'/bugs',{title:'Member reported bug',severity:'LOW',affectedArea:'UI',reproductionSteps:'Synthetic fixture',expectedResult:'Expected',actualResult:'Actual'},memberToken);assert.equal(otherBug.status,201);
 await page.goto(uiBase+'/projects/'+projectId+'/bugs');await page.getByRole('link',{name:'Member reported bug',exact:true}).waitFor();
 const filtered=responseFor(r=>r.url().includes('/bugs?')&&new URL(r.url()).searchParams.get('reportedByMe')==='true');
 await page.getByLabel('Bug scope',{exact:true}).selectOption('reported');const reports=await filtered;assert.equal(reports.status(),200);assert.equal((await reports.json()).totalElements,1);
 await page.getByRole('link',{name:'Keyboard bug',exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'Member reported bug',exact:true}).count(),0);await page.getByText(/1 total bugs/).waitFor();
 const empty=responseFor(r=>r.url().includes('/bugs?')&&new URL(r.url()).searchParams.get('assignedToMe')==='true');await page.getByLabel('Bug scope',{exact:true}).selectOption('assigned');const emptyResponse=await empty;assert.equal(emptyResponse.status(),200);assert.equal(new URL(emptyResponse.url()).searchParams.has('reportedByMe'),false);assert.equal((await emptyResponse.json()).totalElements,0);await page.getByText(/0 total bugs/).waitFor();
 pass('Bug scope uses one authenticated database selector at a time and and accurate totals rather than filtering a loaded page');

 const fallbackTargets=['https://example.invalid/', '//example.invalid/', '/projects/22222222-2222-4222-8222-222222222222/board', '/projects/'+projectId+'/settings'];
 for(const destination of fallbackTargets){
  await page.goto(uiBase+'/projects/'+projectId+'/work-items/'+taskId+'?returnTo='+encodeURIComponent(destination));await page.getByLabel('Title',{exact:true}).waitFor();await page.getByRole('button',{name:'Back to Planning',exact:true}).click();await page.waitForURL(u=>u.origin===uiBase&&u.pathname==='/projects/'+projectId+'/planning');
 }
 await page.goto(uiBase+'/projects/'+projectId+'/work-items/'+taskId);await page.getByRole('button',{name:'Back to Planning',exact:true}).waitFor();
 pass('External, protocol-relative, cross-project and non-work return paths fail closed; direct detail links have a safe fallback');
 const boardOrigin='/projects/'+projectId+'/board?scope=mine&type=TASK&status=TODO&page=1';
 await page.goto(uiBase+'/projects/'+projectId+'/work-items/'+taskId+'?returnTo='+encodeURIComponent(boardOrigin));await page.getByLabel('Title',{exact:true}).waitFor();
 assert.equal((await backend('projects/'+projectId+'/configuration',{enabledViews:['LIST']},ownerToken,'PATCH')).status,200);
 await page.getByRole('button',{name:'Back to Board',exact:true}).click();await page.getByRole('alert').filter({hasText:'optional view is disabled'}).waitFor();assert.equal(await page.getByRole('link',{name:title,exact:true}).count(),0);
 await page.getByRole('link',{name:'Open Planning',exact:true}).click();await page.waitForURL(u=>u.pathname.endsWith('/planning'));
 assert.equal((await backend('projects/'+projectId+'/configuration',{enabledViews:['LIST','BOARD']},ownerToken,'PATCH')).status,200);
 pass('Returning to a newly disabled Board rechecks configuration and offers authorized Planning instead of restoring stale capabilities');
 // Real MEMBER preferences store inactive settings; the frontend preserves rather than pretending to apply them.
 assert.equal((await backend('projects/'+projectId+'/preferences/me',{filters:{priority:'HIGH'},sort:'DUE_DATE_ASC',groupBy:'TYPE'},memberToken,'PATCH')).status,200);
 await logout();await signIn(accounts.member);await page.goto(uiBase+'/projects/'+projectId+'/preferences');await page.getByLabel('Preferred view',{exact:true}).waitFor();
 for(const label of ['Preference priority','Preference sort','Preference group'])assert(await page.getByLabel(label,{exact:true}).isDisabled());
 assert.equal(await page.getByLabel('Preference priority',{exact:true}).inputValue(),'HIGH');await page.getByText('Saved only · not applied by current work screens',{exact:true}).waitFor();
 await page.getByLabel('Preferred view',{exact:true}).selectOption('BOARD');await page.getByLabel('Preference type',{exact:true}).selectOption('TASK');await page.getByLabel('Preference status',{exact:true}).selectOption('TODO');await page.getByLabel('Preference bug status',{exact:true}).selectOption('REPORTED');
 let patches=0;page.on('request',r=>{if(r.url().endsWith('/preferences/me')&&r.method()==='PATCH')patches++;});
 await page.getByRole('button',{name:'Save my preferences',exact:true}).click();await page.getByRole('alert').filter({hasText:'Ordinary status cannot be combined'}).waitFor();assert.equal(patches,0);assert.equal(await page.getByLabel('Preference bug status',{exact:true}).inputValue(),'REPORTED');
 await page.getByLabel('Preference bug status',{exact:true}).selectOption('');
 pass('Preferences label inactive settings and reject incompatible filters locally without losing selections or calling the backend');
 let rejectOnce=true;
 await page.route(apiBase+'projects/*/preferences/me',async route=>{
  if(rejectOnce&&route.request().method()==='PATCH'){rejectOnce=false;const body=route.request().postDataJSON();body.filters.priority='URGENT';await route.continue({postData:JSON.stringify(body)});}else await route.continue();
 });
 const rejected=responseFor(r=>r.url().endsWith('/preferences/me')&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save my preferences',exact:true}).click();assert.equal((await rejected).status(),400);await page.getByRole('alert').waitFor();assert.equal(await page.getByLabel('Preferred view',{exact:true}).inputValue(),'BOARD');assert.equal(await page.getByLabel('Preference type',{exact:true}).inputValue(),'TASK');assert.equal(await page.getByLabel('Preference status',{exact:true}).inputValue(),'TODO');
 const prefSaved=responseFor(r=>r.url().endsWith('/preferences/me')&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Save my preferences',exact:true}).click();const prefResponse=await prefSaved;assert.equal(prefResponse.status(),200);const persisted=await prefResponse.json();assert.equal(persisted.preferences.filters.priority,'HIGH');assert.equal(persisted.preferences.sort,'DUE_DATE_ASC');assert.equal(persisted.preferences.groupBy,'TYPE');
 await page.getByRole('status').filter({hasText:'Personal preferences saved'}).waitFor();await page.reload();assert.equal(await page.getByLabel('Preferred view',{exact:true}).inputValue(),'BOARD');
 await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);await page.evaluate(()=>window.scrollTo(0,0));await page.screenshot({path:path.join(shots,'mobile-preferences.png'),fullPage:true});assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));await page.setViewportSize({width:1280,height:900});
 pass('Real server rejection preserves editable and inactive saved preferences; retry persists and announces success without an app-wide live region');
 for(const label of ['creator','manager','viewer']){
  await logout();await signIn(accounts[label]);await page.goto(uiBase+'/projects/'+projectId+'/preferences');await page.getByRole('alert').waitFor();assert.equal(await page.getByLabel('Preferred view',{exact:true}).count(),0);
 }
 await logout();await signIn(accounts.viewer);await page.goto(uiBase+'/projects/'+projectId+'/work-items/'+taskId+'?returnTo='+encodeURIComponent(boardOrigin));await page.getByText('Viewers do not have access to internal work items.',{exact:true}).waitFor();assert.equal(await page.getByLabel('Title',{exact:true}).count(),0);
 pass('Owner/Manager/Viewer remain excluded from Member preferences; Viewer cannot restore an internal task workspace');
 assert.equal(errors.length,0);console.log('Synthetic UI screenshots: '+shots);console.log('RESULT: '+passed+' usability browser scenarios passed');
} catch(error) {
 if(page&&!page.isClosed())console.log('Usability diagnostic: '+JSON.stringify({path:new URL(page.url()).pathname,alerts:await page.locator('[role="alert"]').allTextContents()}));
 throw error;
} finally {
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
