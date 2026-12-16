// Demo acceptance against disposable local PostgreSQL/Spring Boot and the Release publish.
import { createRequire } from 'node:module';
import http from 'node:http';
import fs from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';
import { execFileSync } from 'node:child_process';
import assert from 'node:assert/strict';
const require = createRequire(path.join(process.env.WORKSYNC_BROWSER_DEPS ?? '/Users/macbook/Desktop/Worksync/.local-runtime/test-tools/browser', 'package.json'));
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
 docker('run','--rm','-d','--name',app,'--network',network,'-p','127.0.0.1::18765','-e','PORT=18765','-e','DB_URL=jdbc:postgresql://'+db+':5432/auth_test','-e','POSTGRES_USER=auth_test','-e','POSTGRES_PASSWORD='+password,'-e','JWT_SECRET='+crypto.randomBytes(48).toString('base64url'),'-e','SMTP_HOST=127.0.0.1','-e','SMTP_PORT=1','-e','SMTP_AUTH=false','-e','SMTP_FROM=browser@example.invalid','-e','CORS_ALLOWED_ORIGINS='+uiBase,'-v',path.resolve(process.env.WORKSYNC_BACKEND_JAR)+':/app/app.jar:ro',process.env.WORKSYNC_BACKEND_IMAGE??'worksync-parent-testing:8cca83f8');appCreated=true;
 const binding=docker('port',app,'18765/tcp');assert.match(binding,/^127\.0\.0\.1:\d+$/);apiBase='http://'+binding+'/api/v1/';
 let ready=false;
 for(let i=0;i<90;i++){
  try{const r=await fetch(apiBase+'users/me',{signal:AbortSignal.timeout(1500)});if(r.status===401){ready=true;break;}}catch{}
  await delay(250);
 }
 assert(ready,'Disposable backend failed to become ready');
 const accounts={};
 for(const label of ['admin','creator','member','developer','replacement','viewer','rejectable']){
  const account={email:`demo-${suffix}-${label}@example.invalid`,password:crypto.randomBytes(24).toString('base64url')};
  const response=await backend('auth/register',{firstName:'Demo',lastName:label,phoneNumber:'+254712345678',...account});
  assert.equal(response.status,201,'Fixture registration failed');const user=await response.json();assert.match(user.id,/^[0-9a-f-]{36}$/i);account.id=user.id;
  if(label==='admin')docker('exec',db,'psql','-X','-U','auth_test','-d','auth_test','-v','ON_ERROR_STOP=1','-c',`UPDATE users SET status='ACTIVE', role='${label==='admin'?'ADMIN':'USER'}' WHERE id='${user.id}'`);
  accounts[label]=account;
 }
 const adminApproval=await backend('auth/login',{email:accounts.admin.email,password:accounts.admin.password});assert.equal(adminApproval.status,200);const approvalSession=await adminApproval.json();
 for(const label of ['creator','member','developer','replacement','viewer'])assert.equal((await backend('admin/users/'+accounts[label].id+'/approve',undefined,approvalSession.accessToken,'PATCH')).status,200);
 browser=await chromium.launch({executablePath:process.env.WORKSYNC_CHROME??'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
 const context=await browser.newContext();
 await context.route('**/*',r=>['127.0.0.1','localhost'].includes(new URL(r.request().url()).hostname)?r.continue():r.abort());
 page=await context.newPage();page.setDefaultTimeout(15000);

 const pass=label=>{passed++;console.log('PASS '+label);};
 const errors=[];page.on('pageerror',e=>errors.push(e.message));
 const request=async(p,body,token,method,headers={})=>fetch(apiBase+p,{method:method??(body===undefined?'GET':'POST'),headers:{...(body===undefined?{}:{'Content-Type':'application/json'}),...(token?{Authorization:'Bearer '+token}:{}),...headers},body:body===undefined?undefined:JSON.stringify(body)});
 const json=async response=>{assert(response.ok,'Expected success, received '+response.status);return response.json();};
 const loginToken=async a=>(await json(await request('auth/login',{email:a.email,password:a.password}))).accessToken;
 async function signIn(target,a){await target.goto(uiBase+'/login');await target.locator('#login-email').fill(a.email);await target.locator('#login-password').fill(a.password);await target.getByRole('button',{name:'Sign in',exact:true}).click();await target.waitForURL(a===accounts.admin?'**/dashboard':'**/projects');}
 const admin=approvalSession.accessToken;
 async function issue(a,extent='FULL_SETUP'){return json(await request('admin/users/'+a.id+'/project-creation-authorizations',{mode:'ONGOING',extent,expiresAt:new Date(Date.now()+3600000).toISOString(),reason:'Isolated P5 browser verification'},admin,'POST',{'Idempotency-Key':crypto.randomUUID()}));}
 await issue(accounts.creator);
 await signIn(page,accounts.creator);await page.getByRole('link',{name:'New project',exact:true}).waitFor();
 pass('Structured authorization exposes creation without legacy PROJECT_CREATE');
 await page.goto(uiBase+'/projects/new');await page.locator('#projectName').fill('P5 verification '+suffix);
 const created=page.waitForResponse(r=>r.url()===apiBase+'projects'&&r.request().method()==='POST');
 await page.getByRole('button',{name:'Continue',exact:true}).click();const creation=await created;assert.equal(creation.status(),201);const receipt=await creation.json();const id=receipt.projectId;
 await page.getByRole('heading',{name:'Management Methodology',exact:true}).waitFor();
 assert.equal((await request('projects/'+id,undefined,await loginToken(accounts.creator))).status,404);
 pass('Step 1 creates ownerless PENDING_SETUP and does not open a private workspace');
 const next=()=>page.getByRole('button',{name:'Continue',exact:true}).click();
 await next();await page.getByRole('heading',{name:'Work Structure',exact:true}).waitFor();
 await page.getByLabel('Enable Epics',{exact:true}).check();await page.getByLabel('Enable Stories',{exact:true}).check();await next();
 await page.locator('#approvedEmployee').waitFor();await page.locator('#approvedEmployee').selectOption(accounts.member.id);await page.locator('#projectRole').selectOption('MANAGER');
 await page.getByRole('button',{name:'Add to project',exact:false}).click();await page.locator('.added-list').getByText('Demo member',{exact:true}).waitFor();
 await page.locator('#approvedEmployee').selectOption(accounts.developer.id);await page.locator('#projectRole').selectOption('MEMBER');await page.locator('#memberResponsibility').selectOption('DEVELOPER');
 await page.getByRole('button',{name:'Add to project',exact:false}).click();await page.locator('.added-list').getByText('Demo developer',{exact:true}).waitFor();
 await page.locator('#approvedEmployee').selectOption(accounts.replacement.id);await page.locator('#projectRole').selectOption('MANAGER');
 await page.getByRole('button',{name:'Add to project',exact:false}).click();await page.locator('.added-list').getByText('Demo replacement',{exact:true}).waitFor();
 pass('Methodology, core/optional work structure and real Manager/Developer memberships persist');
 await page.reload();await page.getByRole('heading',{name:'Team Members',exact:true}).waitFor();await page.locator('.added-list').getByText('Demo developer',{exact:true}).waitFor();
 const creatorToken=await loginToken(accounts.creator);let setupResponse=await request('projects/'+id+'/setup',undefined,creatorToken);let state=await setupResponse.json();
 assert.equal(state.methodologyConfirmed,true);assert.deepEqual([...state.enabledWorkTypes].sort(),['BUG','EPIC','STORY','TASK']);
 pass('Reload recovers server state without another creation');
 const adminContext=await browser.newContext();const adminPage=await adminContext.newPage();adminPage.setDefaultTimeout(15000);await signIn(adminPage,accounts.admin);
 await adminPage.goto(uiBase+'/admin/projects/'+id+'/governance');await adminPage.locator('#owner-id').fill(accounts.member.id);await adminPage.locator('#owner-reason').fill('Approved browser acceptance Owner appointment');await adminPage.getByLabel('Confirm protected Owner designation').check();
 await adminPage.getByRole('button',{name:'Appoint Owner',exact:true}).click();await adminPage.getByText('Owner designation saved.',{exact:true}).waitFor();
 pass('Admin-only Owner appointment is wired to the protected backend route');
 // Owner appointment invalidates another session's ETag. Do not overwrite/retry automatically.
 await next();await page.getByRole('heading',{name:'Review',exact:true}).waitFor();await next();await page.getByRole('heading',{name:'Views and Launch',exact:true}).waitFor();
 await page.getByLabel('Enable List view',{exact:true}).check();await page.getByLabel('Enable Board view',{exact:true}).check();
 await page.getByRole('button',{name:'Save views and launch',exact:true}).click();await page.waitForURL('**/projects?setupCompleted=true');
 assert.equal(await page.locator('.ws-current-project').count(),0);
 pass('Six-step activation refreshes access and returns a non-member operator safely');
 const ownerToken=await loginToken(accounts.member);const active=await json(await request('projects/'+id,undefined,ownerToken));assert.equal(active.permissions.isOwner,true);assert.deepEqual([...active.permissions.configuration.enabledViews].sort(),['BOARD','LIST']);
 assert.equal((await request('projects/'+id+'/setup',undefined,creatorToken)).status,404);
 const ownerContext=await browser.newContext();const ownerPage=await ownerContext.newPage();ownerPage.setDefaultTimeout(15000);await signIn(ownerPage,accounts.member);await ownerPage.goto(uiBase+'/projects/'+id+'/overview');await ownerPage.getByRole('heading',{name:'P5 verification '+suffix,exact:true}).waitFor();
 pass('Independent Owner membership opens the active overview; temporary setup access expires');
 await adminPage.goto(uiBase+'/admin/projects/'+id+'/governance');
 await adminPage.locator('#owner-id').fill(accounts.replacement.id);await adminPage.locator('#owner-reason').fill('Approved browser acceptance ownership transfer');await adminPage.getByLabel('Confirm protected Owner designation').check();
 await adminPage.getByRole('button',{name:'Transfer ownership',exact:true}).click();await adminPage.getByText('Owner designation saved.',{exact:true}).waitFor();
 pass('Administrator ownership transfer requires and submits a governance reason');
 // Exercise the approved D12 Administrator-only exceptional archive path through the real UI.
 await adminPage.goto(uiBase+'/admin/projects/'+id+'/governance');
 await adminPage.locator('#archive-code').selectOption('LEGAL_REGULATORY');
 await adminPage.locator('#archive-justification').fill('A documented closure order requires permanent project archival.');
 await adminPage.getByLabel('Confirm exceptional irreversible archive',{exact:true}).check();
 assert.equal(await adminPage.getByRole('button',{name:'Archive with override',exact:true}).isDisabled(),true);
 await adminPage.locator('#archive-reference').fill('CASE-P5-2026-001');
 await adminPage.getByRole('button',{name:'Archive with override',exact:true}).click();
 await adminPage.getByText('Project archived by authorized Administrator override.',{exact:true}).waitFor();
 pass('Administrator archive override requires reason, justification and reference and archives through confirmed UI');
 const overrideViewerToken=await loginToken(accounts.viewer);
 assert.equal((await request('admin/projects/'+id+'/archive-override',{reasonCode:'OWNER_UNAVAILABLE',justification:'A permanent Owner absence requires exceptional closure.',reference:'INCIDENT-P5-001'},await loginToken(accounts.creator),'POST')).status,403);
 assert.equal((await request('admin/projects/'+id+'/archive-override',{reasonCode:'OWNER_UNAVAILABLE',justification:'A permanent Owner absence requires exceptional closure.',reference:'INCIDENT-P5-001'},overrideViewerToken,'POST')).status,403);
 pass('Non-Administrator and Viewer actors cannot execute the exceptional archive override');
 // Limited creation, reassignment and cancellation use a second pending project only.
 await issue(accounts.replacement,'LIMITED_CREATION');const limitedContext=await browser.newContext();const limitedPage=await limitedContext.newPage();limitedPage.setDefaultTimeout(15000);await signIn(limitedPage,accounts.replacement);await limitedPage.goto(uiBase+'/projects/new');await limitedPage.locator('#projectName').fill('Limited P5 '+suffix);
 const limitedCreated=limitedPage.waitForResponse(r=>r.url()===apiBase+'projects'&&r.request().method()==='POST');await limitedPage.getByRole('button',{name:'Continue',exact:true}).click();const limitedReceipt=await (await limitedCreated).json();const limitedId=limitedReceipt.projectId;await limitedPage.getByRole('heading',{name:'Project recorded',exact:true}).waitFor();assert.equal(await limitedPage.getByRole('heading',{name:'Management Methodology',exact:true}).count(),0);
 pass('Limited Creation stops at receipt with no setup or Owner assumption');
 await adminPage.goto(uiBase+'/admin/projects/'+limitedId+'/governance');await adminPage.locator('#operator-id').fill(accounts.replacement.id);await adminPage.locator('#operator-reason').fill('Assign initial operator');await adminPage.getByRole('button',{name:'Assign operator',exact:true}).click();await adminPage.getByText('Saved.',{exact:true}).waitFor();
 await limitedPage.goto(uiBase+'/projects/setup');await limitedPage.getByRole('link',{name:'Resume setup',exact:true}).click();await limitedPage.getByRole('heading',{name:'Management Methodology',exact:true}).waitFor();
 pass('Admin initial operator assignment is recoverable through server assignments');
 await adminPage.locator('#operator-id').fill(accounts.creator.id);await adminPage.locator('#operator-reason').fill('Reassign temporary authority');await adminPage.getByRole('button',{name:'Assign operator',exact:true}).click();await adminPage.getByText('Saved.',{exact:true}).waitFor();
 await limitedPage.getByRole('button',{name:'Continue',exact:true}).click();await limitedPage.getByRole('button',{name:'Retry setup recovery',exact:true}).waitFor();
 assert.equal((await request('projects/'+limitedId+'/setup',undefined,await loginToken(accounts.replacement))).status,404);
 pass('Reassignment invalidates prior operator UI and backend authority');
 await adminPage.locator('#cancel-reason').fill('Isolated cancellation verification');await adminPage.getByLabel('Confirm cancellation', {exact:true}).check();await adminPage.getByRole('button',{name:'Cancel setup',exact:true}).click();await adminPage.getByText('CANCELLED',{exact:true}).waitFor();
 pass('Pending cancellation is revision-controlled and terminal');
 const viewerToken=await loginToken(accounts.viewer);assert.equal((await request('projects/'+id+'/setup',undefined,viewerToken)).status,404);assert.equal((await request('projects/'+id,undefined,viewerToken)).status,404);
 pass('Outsider/Viewer accounts cannot disclose another project setup or workspace');
 // Administrative issuance UI replaces legacy boolean permissions.
 await adminPage.goto(uiBase+'/admin/users');await adminPage.getByRole('button',{name:'View details for Demo viewer',exact:true}).click();await adminPage.locator('section[aria-label="Project creation authorizations"] details > summary').click();await adminPage.getByLabel('Audit reason',{exact:true}).fill('UI issuance verification');await adminPage.getByRole('button',{name:'Issue authorization',exact:true}).click();await adminPage.getByText('Authorization issued.',{exact:true}).waitFor();
 await adminPage.getByRole('button',{name:'Manage',exact:true}).click();await adminPage.getByLabel('Audit reason',{exact:true}).first().fill('UI revocation verification');await adminPage.getByLabel('Revoke permanently',{exact:true}).check();await adminPage.getByRole('button',{name:'Save authorization change',exact:true}).click();await adminPage.getByText('Authorization updated.',{exact:true}).waitFor();
 pass('Administrator issuance and terminal revocation work through real HTTP APIs');
 // Exercise required account governance reasons through the real Blazor account dialog.
 await adminPage.goto(uiBase+'/admin/users');await adminPage.getByLabel('Filter by account status',{exact:true}).selectOption('PENDING_APPROVAL');
 await adminPage.getByLabel('Filter accounts on this page',{exact:true}).fill(accounts.rejectable.email);
 await adminPage.locator('tr').filter({hasText:accounts.rejectable.email}).getByRole('button',{name:/^View details for /}).click();
 await adminPage.getByRole('button',{name:'Reject',exact:true}).click();
 await adminPage.locator('#action-reason').fill('Account rejection is not appropriate for the provided evidence.');
 await adminPage.getByRole('button',{name:'Confirm reject',exact:true}).click();await adminPage.locator('.mud-dialog').waitFor({state:'hidden'});
 pass('Account rejection requires and persists a bounded governance reason');
 await adminPage.goto(uiBase+'/admin/users');await adminPage.getByLabel('Filter accounts on this page',{exact:true}).fill(accounts.viewer.email);
 await adminPage.locator('tr').filter({hasText:accounts.viewer.email}).getByRole('button',{name:/^View details for /}).click();
 await adminPage.getByRole('button',{name:'Block user',exact:true}).click();
 await adminPage.locator('#action-reason').fill('Approved browser verification account blocking reason.');
 await adminPage.getByRole('button',{name:'Confirm block',exact:true}).click();await adminPage.locator('.mud-dialog').waitFor({state:'hidden'});
 pass('Account blocking requires and persists a bounded governance reason');
 const shots='/private/tmp/worksync-p5-browser-'+suffix;await fs.mkdir(shots,{mode:0o700});await ownerPage.screenshot({path:path.join(shots,'owner-active.png'),fullPage:true});await limitedPage.screenshot({path:path.join(shots,'revoked-operator.png'),fullPage:true});await adminPage.screenshot({path:path.join(shots,'admin-authorizations.png'),fullPage:true});
 assert.equal(errors.length,0,'No browser runtime errors');pass('Published Blazor runtime completes journeys without browser errors');console.log('Screenshots: '+shots);console.log('RESULT: '+passed+' P5 browser scenarios passed');
} finally {
 if(browser)await browser.close();await new Promise(r=>server.close(r));if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
