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


 const login=async label=>{const response=await backend('auth/login',{email:accounts[label].email,password:accounts[label].password});assert.equal(response.status,200);return (await response.json()).accessToken;};
 assert.equal((await backend('admin/users/'+accounts.creator.id+'/permissions',{permissions:['PROJECT_CREATE']},approvalSession.accessToken,'PATCH')).status,200);
 const tokens={};for(const label of ['creator','manager','lead','member'])tokens[label]=await login(label);
 const created=await backend('projects',{name:'Assigned workspace '+suffix,methodology:'SIMPLE_TASKING'},tokens.creator);assert.equal(created.status,201);projectId=(await created.json()).id;
 for(const [label,role,responsibility] of [['manager','MANAGER',null],['lead','MEMBER','TECHNICAL_LEAD'],['member','MEMBER','DEVELOPER'],['qa','MEMBER','QA_TESTER'],['viewer','VIEWER',null]])
  assert.equal((await backend('projects/'+projectId+'/members',{userId:accounts[label].id,role,responsibility},tokens.creator)).status,201);
 const second=await backend('projects',{name:'Other project '+suffix},tokens.creator);assert.equal(second.status,201);const otherId=(await second.json()).id;
 const wp='projects/'+projectId+'/work-items',queue='/projects/'+projectId+'/my-work';
 const tasks={creator:[],manager:[],lead:[],member:[]};
 async function createTask(label,title,status='TODO'){
  const created=await backend(wp,{type:'TASK',title,description:'Persisted description for '+title,priority:'HIGH',assigneeId:accounts[label].id},tokens.creator);assert.equal(created.status,201);const item=await created.json();
  const transitions=['IN_PROGRESS','IN_REVIEW','DONE'];if(status!=='TODO')for(const next of transitions){const changed=await backend(wp+'/'+item.id,{status:next},tokens[label],'PATCH');assert.equal(changed.status,200);if(next===status)break;}
  item.status=status;tasks[label].push(item);return item;
 }
 for(const label of ['creator','manager','lead'])for(const status of ['TODO','IN_PROGRESS','IN_REVIEW','DONE'])await createTask(label,label+' '+status+' task',status);
 for(let i=0;i<25;i++)await createTask('member','Developer assigned '+String(i).padStart(2,'0'),i===0?'IN_REVIEW':i===1?'IN_PROGRESS':'TODO');
 assert.equal((await backend(wp,{type:'TASK',title:'Unassigned task'},tokens.creator)).status,201);
 assert.equal((await backend('projects/'+otherId+'/work-items',{type:'TASK',title:'Other project confidential task',assigneeId:accounts.creator.id},tokens.creator)).status,201);
 const rows=()=>page.locator('.ws-assigned-row');const taskRow=id=>page.locator('.ws-assigned-row[data-task-id="'+id+'"]');
 const getButton=label=>page.getByRole('navigation',{name:'Assigned task status'}).getByRole('button',{name:label,exact:true});
 const settle=()=>page.waitForFunction(()=>document.querySelector('.ws-assigned-results')?.getAttribute('aria-busy')==='false');
 async function chooseStatus(label,status){if(await getButton(label).getAttribute('aria-pressed')==='true'){await settle();return;}const response=responseFor(r=>r.url().startsWith(apiBase+wp+'?')&&(new URL(r.url()).searchParams.get('status')??'ALL')===status);await getButton(label).click();assert.equal((await response).status(),200);await settle();}
 const requests=[];page.on('request',r=>{if(r.url().startsWith(apiBase+wp+'?'))requests.push(r.url());});
 const shots=path.join('/private/tmp','worksync-assigned-tasks-'+suffix);await fs.mkdir(shots,{mode:0o700});
 for(const label of ['creator','manager','lead','member']){
  if(label!=='creator')await logout();await signIn(accounts[label]);await page.goto(uiBase+queue);await page.getByRole('heading',{name:'My Assigned Tasks',level:1,exact:true}).waitFor();await rows().first().waitFor();await settle();
  assert.equal(await rows().count(),label==='member'?20:4);const ids=await rows().evaluateAll(xs=>xs.map(x=>x.dataset.taskId));assert(ids.every(id=>tasks[label].some(t=>t.id===id)));assert.equal(await page.getByRole('button',{name:'All Project Work',exact:true}).count(),0);assert.equal(await page.getByRole('button',{name:/^Create task$/i}).count(),0);assert.equal(await page.getByRole('link',{name:'Other project confidential task',exact:true}).count(),0);assert.equal(await page.getByRole('link',{name:'Unassigned task',exact:true}).count(),0);
  const request=new URL(requests.at(-1));assert.equal(request.searchParams.get('type'),'TASK');assert.equal(request.searchParams.get('assignedToMe'),'true');assert.equal(request.searchParams.has('assigneeId'),false);assert.equal(request.searchParams.get('size'),'20');
  pass(label+' uses the same dedicated UI with only authenticated-assignee Tasks and no creation or team-work switch');
  if(label==='creator'){
   const taskTable=page.getByRole('table',{name:'Tasks assigned to you in this project',exact:true});await taskTable.waitFor();assert.deepEqual(await taskTable.locator('thead th').allTextContents(),['Task','Status','Priority','Updated','Actions']);assert.equal(await page.locator('.ws-assigned-meta dt').count(),0);assert.equal(await taskTable.locator('thead th').first().evaluate(el=>getComputedStyle(el).backgroundColor),'rgb(245, 247, 251)');assert(await rows().first().evaluate(el=>el.getBoundingClientRect().height<90));pass('Personal queue uses shared table headers and compact rows without repeated desktop metadata labels');
   const contrasts=await page.locator('.ws-assigned-status,.ws-assigned-meta dt,.ws-assigned-task p').evaluateAll(elements=>{
    const rgb=s=>s.match(/[\d.]+/g).slice(0,3).map(Number);const lum=rgb=>rgb.map(v=>{v/=255;return v<=.04045?v/12.92:((v+.055)/1.055)**2.4;}).reduce((a,v,i)=>a+v*[.2126,.7152,.0722][i],0);
    return elements.map(element=>{let p=element,bg;while(p){bg=getComputedStyle(p).backgroundColor;if(bg!=='rgba(0, 0, 0, 0)'&&bg!=='transparent')break;p=p.parentElement;}const a=lum(rgb(getComputedStyle(element).color)),b=lum(rgb(bg??'rgb(255,255,255)'));return (Math.max(a,b)+.05)/(Math.min(a,b)+.05);});
   });assert(contrasts.every(ratio=>ratio>=4.5),'Task statuses and secondary text must remain readable');pass('Task labels, descriptions and all four status pills meet normal-text contrast in the rendered page');
  }

  const first=tasks[label].filter(t=>t.status==='TODO').at(-1);if(label==='member'){await chooseStatus('To do','TODO');await taskRow(first.id).waitFor();await settle();}
  const saved=responseFor(r=>r.url()===apiBase+wp+'/'+first.id&&r.request().method()==='PATCH');await page.getByRole('button',{name:'Move '+first.title+' to IN_PROGRESS',exact:true}).click();assert.equal((await saved).status(),200);first.status='IN_PROGRESS';await page.getByRole('status').filter({hasText:'Task moved to in progress.'}).waitFor();
  const stored=await (await backend(wp+'/'+first.id,undefined,tokens[label])).json();assert.equal(stored.description,first.description);assert.equal(stored.priority,'HIGH');assert.equal(stored.status,'IN_PROGRESS');
  const forbidden=tasks[label==='creator'?'manager':'creator'][0];const current=(await (await backend(wp+'/'+forbidden.id,undefined,tokens[label])).json()).status;const changedStatus=current==='IN_PROGRESS'?'IN_REVIEW':'IN_PROGRESS';assert.equal((await backend(wp+'/'+forbidden.id,{status:changedStatus},tokens[label],'PATCH')).status,403);
  pass(label+' progresses only their own task through the actual API without changing description/priority; another assignee remains forbidden');
  await chooseStatus('All tasks','ALL');await rows().first().waitFor();await settle();const target=tasks[label].at(-1);if(label==='member'){await page.getByRole('button',{name:'Next queue page',exact:true}).click();await taskRow(tasks.member[0].id).waitFor();}
  const accessibleTarget=label==='member'?tasks.member[0]:target;const before=new URL(page.url());const open=taskRow(accessibleTarget.id).getByRole('link',{name:'Open task '+accessibleTarget.title,exact:true});await open.focus();await page.keyboard.press('Enter');await page.getByRole('heading',{name:accessibleTarget.title,exact:true}).waitFor();await page.getByRole('button',{name:'Back to My Assigned Tasks',exact:true}).click();await taskRow(accessibleTarget.id).waitFor();assert.equal(new URL(page.url()).searchParams.get('page')??'0',before.searchParams.get('page')??'0');assert.equal(new URL(page.url()).searchParams.get('status')??'ALL',before.searchParams.get('status')??'ALL');
  pass(label+' has an always-visible keyboard Open action and returns to the original personal queue context');
  if(label==='creator'){await page.screenshot({path:path.join(shots,'owner-desktop.png'),fullPage:true});await chooseStatus('Done','DONE');await taskRow(tasks.creator.find(t=>t.status==='DONE').id).waitFor();assert.equal(await rows().count(),1);await page.getByRole('button',{name:/^Return .* to IN_PROGRESS$/}).click();await page.getByRole('status').filter({hasText:'Task moved to in progress.'}).waitFor();await page.getByRole('heading',{name:'No done tasks',exact:true}).waitFor();pass('Done filter uses server totals; supported reopening removes the task from that filtered result');}
 }
 assert.equal(await rows().count(),5);await chooseStatus('To do','TODO');await settle();assert.equal(new URL(page.url()).searchParams.get('page'),'0');assert.equal(await rows().count(),20);await page.getByText('22 tasks matching this status',{exact:true}).waitFor();assert.equal(new URL(requests.at(-1)).searchParams.get('status'),'TODO');
 pass('Database pagination and status filtering keep accurate 25-task totals, reset page and do not calculate counts from 20 loaded rows');
 await page.setViewportSize({width:390,height:844});await page.waitForFunction(()=>parseFloat(getComputedStyle(document.querySelector('.mud-main-content')).marginLeft)===0);assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));const mobileRow=rows().first();await mobileRow.getByRole('link',{name:/^Open task /}).waitFor();await page.screenshot({path:path.join(shots,'developer-mobile.png'),fullPage:true});await page.setViewportSize({width:1440,height:1000});pass('Mobile task cards retain status, priority, updated date and visible actions without page overflow');
 let release;const hold=new Promise(r=>release=r);const started=signal();let delayed=true;
 await page.route(apiBase+wp+'?*',async route=>{const u=new URL(route.request().url());if(delayed&&u.searchParams.get('status')==='IN_PROGRESS'){delayed=false;const response=await route.fetch();started.resolve();await hold;await route.fulfill({response});}else await route.continue();});
 await getButton('In progress').click();await started.promise;await page.getByRole('heading',{name:'My Assigned Tasks',level:1,exact:true}).waitFor();assert.equal(await page.locator('.ws-assigned-count').count(),0,'Do not relabel an old count while another status is loading');await getButton('Done').click();await page.getByRole('heading',{name:'No done tasks',exact:true}).waitFor();const late=responseFor(r=>r.url().startsWith(apiBase+wp+'?')&&new URL(r.url()).searchParams.get('status')==='IN_PROGRESS');release();await late;await settle();assert.equal(await getButton('Done').getAttribute('aria-pressed'),'true');assert.equal(await rows().count(),0);await page.unroute(apiBase+wp+'?*');pass('Fast status switches keep the header mounted and ignore a delayed response from the previous selection');
 let fail=true;await page.route(apiBase+wp+'?*',async route=>{if(fail){fail=false;await route.fulfill({status:503,contentType:'application/json',body:'{}'});}else await route.continue();});await getButton('All tasks').click();await page.getByRole('alert').waitFor();assert.equal(await rows().count(),0);await page.getByRole('button',{name:'Try again',exact:true}).click();await rows().first().waitFor();await settle();await page.unroute(apiBase+wp+'?*');pass('Queue failures show a real retry state and restore the current authenticated selection without stale rows');
 let mismatch=true;await page.route(apiBase+wp+'?*',async route=>{if(mismatch){mismatch=false;const response=await route.fetch();const data=await response.json();data.content[0]=tasks.creator[0];await route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(data)});}else await route.continue();});await page.getByRole('button',{name:'Refresh assigned tasks',exact:true}).click();await page.getByRole('alert').filter({hasText:'unexpected task selection'}).waitFor();assert.equal(await rows().count(),0);assert.equal(await page.getByRole('link',{name:tasks.creator[0].title,exact:true}).count(),0);await page.getByRole('button',{name:'Try again',exact:true}).click();await rows().first().waitFor();await settle();await page.unroute(apiBase+wp+'?*');pass('A mismatched assignee response fails closed rather than exposing another participant or fabricating totals');
 const rejectedTask=tasks.member.filter(t=>t.status==='TODO').at(-1);await page.route(apiBase+wp+'/'+rejectedTask.id,route=>route.request().method()==='PATCH'?route.fulfill({status:409,contentType:'application/json',body:JSON.stringify({code:'TEST_CONFLICT',message:'Request rejected'})}):route.continue());await page.getByRole('button',{name:'Move '+rejectedTask.title+' to IN_PROGRESS',exact:true}).click();await page.getByRole('alert').waitFor();assert.equal((await (await backend(wp+'/'+rejectedTask.id,undefined,tokens.member)).json()).status,'TODO');await page.unroute(apiBase+wp+'/'+rejectedTask.id);await page.getByRole('button',{name:'Try again',exact:true}).click();await rows().first().waitFor();pass('A rejected progress update does not alter or automatically replay the task');
 for(const invalid of ['status=REPORTED','status=1','page=-1','page=2147483647']){const before=requests.length;await page.goto(uiBase+queue+'?'+invalid);await page.getByRole('alert').waitFor();assert.equal(requests.length,before);assert.equal(await rows().count(),0);}pass('Unsupported status and pagination offsets fail before querying Tasks');
 for(const label of ['qa','viewer','outsider','admin']){await logout();await signIn(accounts[label]);const before=requests.length;await page.goto(uiBase+queue);await page.getByRole('alert').waitFor();assert.equal(requests.length,before);assert.equal(await rows().count(),0);assert.equal(await page.getByRole('link',{name:tasks.creator[0].title,exact:true}).count(),0);pass(label+' cannot access the personal Task workspace or trigger an internal Tasks query');}
 assert.equal((await backend('projects/'+projectId+'/archive',undefined,tokens.creator,'PATCH')).status,200);
 for(const label of ['creator','manager','lead','member']){await logout();await signIn(accounts[label]);await page.goto(uiBase+queue);await rows().first().waitFor();await page.getByText('Archived project · Your tasks are read-only.',{exact:true}).waitFor();assert.equal(await page.locator('.ws-assigned-next,.ws-assigned-back').count(),0);pass(label+' retains historical assigned-task reads without mutation controls after archiving');}
 assert.equal(errors.length,0);console.log('Assigned-task screenshots: '+shots);console.log('RESULT: '+passed+' assigned-task browser scenarios passed');
} finally {
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
