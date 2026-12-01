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
const rootIndex = args.indexOf('--publish-root');
const publishRoot = path.resolve(rootIndex >= 0 ? args[rootIndex+1] : 'frontend/bin/Release/net10.0/publish/wwwroot');
await fs.access(path.join(publishRoot,'index.html'));
const suffix=crypto.randomBytes(5).toString('hex');
const network='worksync-auth-ui-'+suffix, db=network+'-db', app=network+'-api';
const password=crypto.randomBytes(24).toString('base64url');
const docker=(...a)=>{try{return execFileSync('docker',a,{encoding:'utf8',stdio:['pipe','pipe','pipe']}).trim();}catch{throw new Error('Local Docker operation failed: '+a[0]);}};
const delay=ms=>new Promise(r=>setTimeout(r,ms)); // Test-only network/readiness simulation.
const signal=()=>{let resolve;const promise=new Promise(r=>resolve=r);return {promise,resolve};};
let apiBase;let browser;let dbCreated=false,appCreated=false,networkCreated=false;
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
async function backend(pathname,body,bearer){
 const headers={'Content-Type':'application/json'};if(bearer)headers.Authorization='Bearer '+bearer;
 return fetch(apiBase+pathname,{method:body===undefined?'GET':'POST',headers,body:body===undefined?undefined:JSON.stringify(body)});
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
 for(const label of ['admin','creator','manager','member','viewer']){
  const account={email:`demo-${suffix}-${label}@example.invalid`,password:crypto.randomBytes(24).toString('base64url')};
  const response=await backend('auth/register',{firstName:'Demo',lastName:label,phoneNumber:'+254712345678',...account});
  assert.equal(response.status,201,'Fixture registration failed');const user=await response.json();assert.match(user.id,/^[0-9a-f-]{36}$/i);account.id=user.id;
  if(label!=='creator')docker('exec',db,'psql','-X','-U','auth_test','-d','auth_test','-v','ON_ERROR_STOP=1','-c',`UPDATE users SET status='ACTIVE', role='${label==='admin'?'ADMIN':'USER'}' WHERE id='${user.id}'`);
  accounts[label]=account;
 }
 browser=await chromium.launch({executablePath:process.env.WORKSYNC_CHROME??'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true});
 const context=await browser.newContext();
 await context.route('**/*',r=>['127.0.0.1','localhost'].includes(new URL(r.request().url()).hostname)?r.continue():r.abort());
 const page=await context.newPage();page.setDefaultTimeout(15000);
 let creates=0,projectId;const errors=[];
 page.on('response',r=>{if(r.url()===apiBase+'projects'&&r.request().method()==='POST'){creates++;}});
 page.on('pageerror',()=>errors.push('Browser runtime error'));
 async function signIn(account){await page.goto(uiBase+'/login');await page.locator('#login-email').fill(account.email);await page.locator('#login-password').fill(account.password);await page.getByRole('button',{name:'Sign in',exact:true}).click();await page.waitForURL('**/dashboard');}
 async function logout(){const done=page.waitForResponse(r=>r.url()===apiBase+'auth/logout');await page.getByRole('button',{name:'Log Out',exact:true}).click();await page.getByRole('button',{name:'Log out',exact:true}).click();assert.equal((await done).status(),204);await page.waitForURL('**/login*');await page.locator('.mud-dialog').waitFor({state:'hidden'});}
 const snapshot=()=>page.evaluate(()=>JSON.parse(sessionStorage.getItem('worksync.auth.session')));
 const pass=label=>{passed++;console.log('PASS '+label);};
 await signIn(accounts.admin);
 await page.getByRole('link',{name:'Approvals',exact:true}).click();
 await page.locator('tr').filter({hasText:accounts.creator.email}).getByRole('button',{name:'Review request'}).click();
 await page.getByRole('button',{name:'Approve user',exact:true}).click();
 const approved=page.waitForResponse(r=>r.url().endsWith('/'+accounts.creator.id+'/approve'));
 await page.getByRole('button',{name:'Confirm approve',exact:true}).click();assert.equal((await approved).status(),200);
 await page.getByRole('button',{name:'Grant access',exact:true}).waitFor();
 const granted=page.waitForResponse(r=>r.url().endsWith('/'+accounts.creator.id+'/permissions')&&r.request().method()==='PATCH');
 await page.getByRole('button',{name:'Grant access',exact:true}).click();assert.equal((await granted).status(),200);await page.locator('.mud-dialog').waitFor({state:'hidden'});
 pass('Admin approval and explicit PROJECT_CREATE grant through real HTTP UI');
 await logout();await signIn(accounts.creator);await page.getByRole('link',{name:'New project',exact:true}).first().click();
 await page.locator('#projectName').fill('Demo Integration '+suffix);await page.locator('#projectGoal').fill('Persist the actual project brief');await page.locator('#startDate').fill('2026-12-01');await page.locator('#targetDate').fill('2026-12-15');
 const next=()=>page.getByRole('button',{name:'Continue',exact:true}).click();
 await next();await page.getByText('STEP 2 OF 6',{exact:false}).first().waitFor();await next();
 // One failed directory load must leave the already-persisted project reusable.
 let failDirectory=true;const failOnce=async route=>{if(failDirectory){failDirectory=false;await route.fulfill({status:503,contentType:'application/json',body:'{}'});}else await route.continue();};
 await page.route(apiBase+'projects/*/eligible-users?*',failOnce);
 const created=page.waitForResponse(r=>r.url()===apiBase+'projects'&&r.request().method()==='POST');await next();const result=await created;if(result.status()!==201){const e=await result.json();console.log(JSON.stringify({code:e.code,message:e.message,fieldErrors:e.fieldErrors}));}assert.equal(result.status(),201);projectId=(await result.json()).id;
 await page.getByRole('button',{name:'Retry eligible users'}).waitFor();await page.getByRole('button',{name:'Retry eligible users'}).click();
 await page.locator('#approvedEmployee option').filter({hasText:'Demo member'}).waitFor({state:'attached'});await page.unrouteAll({behavior:'wait'});
 assert.equal(creates,1);pass('Steps 1–3 create exactly once; Step 4 directory failure retries the same persisted project');
 const session=await snapshot();const saved=await backend('projects/'+projectId,undefined,session.AccessToken);assert.equal(saved.status,200);const details=await saved.json();assert.equal(details.description,'Persist the actual project brief');assert.equal(details.dueDate,'2026-12-15');
 for(const [label,role,responsibility] of [['manager','MANAGER',null],['member','MEMBER','DEVELOPER'],['viewer','VIEWER',null]]){
  await page.locator('#approvedEmployee').selectOption(accounts[label].id);await page.locator('#projectRole').selectOption(role);
  if(responsibility)await page.locator('#memberResponsibility').selectOption(responsibility);
  const added=page.waitForResponse(r=>r.url()===apiBase+'projects/'+projectId+'/members'&&r.request().method()==='POST');await page.getByRole('button',{name:'Add to project',exact:false}).click();assert.equal((await added).status(),201);
  await page.locator('.added-list').getByText('Demo '+label,{exact:true}).waitFor();
 }
 pass('MANAGER, MEMBER/DEVELOPER and VIEWER persist and appear in the wizard team list');
 await page.getByRole('button',{name:'Back',exact:true}).click();await next();await page.locator('#approvedEmployee').waitFor();assert.equal(creates,1);await next();await page.getByText('Choose additional tools',{exact:true}).waitFor();assert.equal(await page.locator('.module-checkbox:enabled').count(),0);await next();
 await page.getByRole('button',{name:'Open project',exact:true}).click();await page.waitForURL('**/projects/'+projectId+'/overview');await page.getByRole('heading',{name:'Demo Integration '+suffix,exact:true}).waitFor();
 await page.locator('.ws-project-select option[value="'+projectId+'"]').waitFor({state:'attached'});assert.equal(await page.getByRole('link',{name:'List view',exact:true}).count(),0);assert.equal(await page.getByRole('link',{name:'Board view',exact:true}).count(),0);assert.equal(creates,1);
 pass('Six-step finish opens the persisted workspace, populates sidebar and keeps optional views disabled');
 // Seed genuine backend Work Items/Bugs to exercise existing read/detail integration.
 const work=await backend('projects/'+projectId+'/work-items',{type:'TASK',title:'Demo persisted task',priority:'MEDIUM'},session.AccessToken);assert.equal(work.status,201);const item=await work.json();
 const bug=await backend('projects/'+projectId+'/bugs',{title:'Demo persisted bug',severity:'LOW',affectedArea:'Demo',reproductionSteps:'Open the local demo',expectedResult:'Expected',actualResult:'Actual'},session.AccessToken);assert.equal(bug.status,201);
 await page.getByRole('link',{name:'Planning',exact:true}).click();await page.getByText('Demo persisted task',{exact:true}).waitFor();await page.getByText('Demo persisted task',{exact:true}).click();await page.waitForURL('**/work-items/'+item.id);await page.getByRole('button',{name:'Back to Work Items',exact:true}).first().click();await page.waitForURL('**/planning');
 await page.getByRole('link',{name:'Bugs',exact:true}).click();await page.getByText('Demo persisted bug',{exact:true}).waitFor();pass('Real Planning list, Work Item detail and Bugs queue load existing backend records');
 await page.reload();await page.getByText('Demo persisted bug',{exact:true}).waitFor();await page.locator('.ws-project-select option[value="'+projectId+'"]').waitFor({state:'attached'});pass('Browser refresh restores project context from the backend');
 // A second real project exercises switching, without adding it to frontend state manually.
 const second=await backend('projects',{name:'Second persisted project'},session.AccessToken);assert.equal(second.status,201);const secondId=(await second.json()).id;
 await page.reload();await page.locator('.ws-project-select').selectOption(secondId);await page.waitForURL('**/'+secondId+'/overview');await page.getByRole('heading',{name:'Second persisted project',exact:true}).waitFor();pass('Project selector switches between authorized persisted projects');
 await logout();await signIn(accounts.member);assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),0);await page.getByRole('link',{name:'My Projects',exact:true}).click();await page.getByText('Demo Integration '+suffix,{exact:true}).first().waitFor();
 await page.getByText('Demo Integration '+suffix,{exact:true}).first().click();await page.waitForURL('**/'+projectId+'/overview');pass('MEMBER without PROJECT_CREATE can list and open their own project');
 await logout();await signIn(accounts.viewer);await page.goto(uiBase+'/projects/'+projectId+'/overview');await page.getByRole('heading',{name:'Demo Integration '+suffix,exact:true}).waitFor();assert.equal(await page.getByRole('link',{name:'Planning',exact:true}).count(),0);assert.equal(await page.getByRole('link',{name:'Bugs',exact:true}).count(),0);assert.equal(await page.getByText('Internal Work Summary',{exact:true}).count(),0);pass('Viewer receives only safe project navigation and no internal work summary');
 await logout();await signIn(accounts.admin);await page.goto(uiBase+'/projects/'+projectId+'/overview');await page.getByText(/not found|not have access/i).first().waitFor();pass('ADMIN without project membership cannot open the private project');
 await page.getByRole('link',{name:'User Management',exact:true}).click();
 await page.locator('tr').filter({hasText:accounts.creator.email}).getByRole('button',{name:'View details',exact:true}).click();
 await page.getByRole('button',{name:'Revoke Project Creation Access',exact:true}).click();
 const revoked=page.waitForResponse(r=>r.url().endsWith('/'+accounts.creator.id+'/permissions')&&r.request().method()==='PATCH');
 await page.getByRole('button',{name:'Confirm revoke-project-create',exact:true}).click();const revokedResponse=await revoked;assert.equal(revokedResponse.status(),200);assert(!(await revokedResponse.json()).permissions.includes('PROJECT_CREATE'));await page.locator('.mud-dialog').waitFor({state:'hidden'});
 await logout();await signIn(accounts.creator);assert.equal(await page.getByRole('link',{name:'New project',exact:true}).count(),0);await page.goto(uiBase+'/projects/'+projectId+'/overview');await page.getByRole('heading',{name:'Demo Integration '+suffix,exact:true}).waitFor();
 const afterRevocation=await snapshot();assert.equal((await backend('projects',{name:'Must not create'},afterRevocation.AccessToken)).status,403);pass('Admin revocation removes creation access without removing existing project ownership');
 assert.equal(errors.length,0,'Unexpected browser runtime errors');
 console.log(`BROWSER RESULT: ${passed} scenarios passed; disposable real backend, no production data changes.`);
 await context.close();
}finally{
 if(browser)await browser.close();await new Promise(r=>server.close(r));
 if(appCreated)docker('stop',app);if(dbCreated)docker('stop',db);if(networkCreated)docker('network','rm',network);
}
