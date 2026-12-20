import test from 'node:test';
import assert from 'node:assert/strict';
import schema from '../native-schema.json' with {type:'json'};
import {createSchoolService,validateSnapshot,ServiceError} from '../service.mjs';
import {AppwriteStore,AppwriteTransport,twilio} from '../appwrite.mjs';

const copy=v=>structuredClone(v);
class MemoryStore {
  rows=new Map();
  async get(id){return this.rows.has(id)?copy(this.rows.get(id)):null;}
  async create(row){if(this.rows.has(row.id))throw new ServiceError(409,'row_conflict');this.rows.set(row.id,copy(row));return copy(row);}
  async swap(id,revision,row){const old=this.rows.get(id);if(!old||old.revision!==revision)throw new ServiceError(409,'revision_conflict');const next={...copy(row),revision:revision+1};this.rows.set(id,next);return copy(next);}
  async list(kind,tenant=null,owner=null){return [...this.rows.values()].filter(r=>r.kind===kind&&(tenant===null||r.tenant===tenant)&&(owner===null||r.owner===owner)).map(copy);}
}
const Store=process.env.MADRASSA_TEST_STORE==='d1'?(await import('./sqlite-fixture.mjs')).SqliteFixture:MemoryStore;
const identities=Object.fromEntries(['owner','admin','parent','other','teacher'].map(id=>[id,{$id:id,email:id+'@example.test',name:id,status:true,emailVerification:true,labels:id==='admin'?['madrassa-admin']:[]}]));
const makeRow=(table,values={})=>Object.fromEntries(Object.entries(schema.tables[table]).map(([name,column])=>[name,name in values?values[name]:column.required?(column.type==='TEXT'?'fixture':0):null]));
function packet(){
 const tables=Object.fromEntries(Object.keys(schema.tables).map(t=>[t,[]]));
 tables.madrassas=[makeRow('madrassas',{id:'school-1',name:'School one',phone:'+255700000001',email:'owner@example.test',head_ustadh_id:'head-1',approval_status:'ACTIVE'})];
 tables.ustadhs=[makeRow('ustadhs',{id:'head-1',madrassa_id:'school-1',full_name:'Head',phone:'+255700000001',head_ustadh:1,active:1}),
  makeRow('ustadhs',{id:'teacher-1',madrassa_id:'school-1',full_name:'Teacher',phone:'+255700000002',head_ustadh:0,active:1}),
  makeRow('ustadhs',{id:'teacher-2',madrassa_id:'school-1',full_name:'Other teacher',phone:'+255700000003',head_ustadh:0,active:1})];
 tables.parents=[makeRow('parents',{id:'parent-1',madrassa_id:'school-1',full_name:'Parent one',phone:'+255700000004',active:1}),makeRow('parents',{id:'parent-2',madrassa_id:'school-1',full_name:'Parent two',phone:'+255700000005',active:1})];
 tables.class_groups=[makeRow('class_groups',{id:'class-1',madrassa_id:'school-1',name:'First class',teacher_id:'teacher-1',active:1}),makeRow('class_groups',{id:'class-2',madrassa_id:'school-1',name:'Other class',teacher_id:'teacher-2',active:1})];
 tables.students=[makeRow('students',{id:'student-1',madrassa_id:'school-1',parent_id:'parent-1',class_id:'class-1',full_name:'Child one',quran_level:'BEGINNER',hifz_level:'NONE',active:1}),makeRow('students',{id:'student-2',madrassa_id:'school-1',parent_id:'parent-2',class_id:'class-2',full_name:'Hidden child',quran_level:'BEGINNER',hifz_level:'NONE',active:1})];
 tables.parent_student_links=[{parent_id:'parent-1',student_id:'student-1',created_at:0},{parent_id:'parent-2',student_id:'student-2',created_at:0}];
 tables.credentials=[makeRow('credentials',{id:'credential-1',madrassa_id:'school-1',account_id:'head-1',role:'USTADH',password_hash:Buffer.alloc(32).toString('base64'),password_salt:Buffer.alloc(16).toString('base64'),active:1,first_login:0})];
 tables.fees=[makeRow('fees',{id:'fee-1',student_id:'student-1',madrassa_id:'school-1',type:'TUITION',amount:10000,status:'UNPAID',locked_at:0}),makeRow('fees',{id:'fee-2',student_id:'student-2',madrassa_id:'school-1',type:'TUITION',amount:20000,status:'UNPAID',locked_at:0})];
 return {format:'edunoor-school',version:1,database_version:10,school_id:'school-1',created_at:0,tables};
}
async function setup(sms={configured:false},options={}){
 const store=new Store();let clock=1700000000000;
 const service=createSchoolService({store,identity:async who=>identities[who],sms,now:()=>clock,...options});
 const call=(action,args={},who='owner')=>service({action,...args},who);
 await call('school.submit',{registration:packet().tables.madrassas[0]});
 await call('admin.review',{schoolId:'school-1',status:'APPROVED',revision:0},'admin');
 await call('snapshot.put',{schoolId:'school-1',packet:packet(),revision:-1});
 return {store,call,advance:ms=>{clock+=ms;}};
}
const rejects=(operation,status,code)=>assert.rejects(operation,error=>error instanceof ServiceError&&error.status===status&&(!code||error.code===code));
async function join(call,who,role,accountId){const invite=await call('invite.create',{schoolId:'school-1',role,accountId});await call('invite.redeem',{code:invite.code},who);return invite;}

test('registration does not trust local ACTIVE and requires independent administrator review',async()=>{
 const store=new Store();const service=createSchoolService({store,identity:async who=>identities[who]});
 const result=await service({action:'school.submit',registration:packet().tables.madrassas[0]},'owner');assert.equal(result.status,'PENDING');
 await rejects(()=>service({action:'snapshot.put',schoolId:'school-1',packet:packet(),revision:-1},'owner'),403,'school_not_approved');
 identities.owner.labels=['madrassa-admin'];
 try{await rejects(()=>service({action:'admin.review',schoolId:'school-1',status:'APPROVED',revision:0},'owner'),403,'independent_review_required');}finally{identities.owner.labels=[];}
 await rejects(()=>service({action:'school.status',schoolId:'school-1'},'other'),403);
});
test('verified identity and server membership cannot be forged with request fields',async()=>{
 const {call}=await setup();await rejects(()=>call('snapshot.get',{schoolId:'school-1',role:'HEAD',userId:'owner'},'other'),403);
 await rejects(()=>call('account',{},'missing'),401);
 const previous=identities.other.emailVerification;identities.other.emailVerification=false;
 try{await rejects(()=>call('account',{},'other'),401);}finally{identities.other.emailVerification=previous;}
});
test('snapshot format rejects foreign tenants, roles and missing relations',()=>{
 assert.equal(validateSnapshot(packet(),'school-1').tables.students.length,2);
 const foreign=packet();foreign.tables.students[0].madrassa_id='other-school';assert.throws(()=>validateSnapshot(foreign,'school-1'),e=>e.status===403);
 const admin=packet();admin.tables.credentials[0].role='ADMIN';assert.throws(()=>validateSnapshot(admin,'school-1'),e=>e.code==='credential_role');
 const relation=packet();relation.tables.students[0].class_id='foreign-class';assert.throws(()=>validateSnapshot(relation,'school-1'),e=>e.code==='foreign_relation');
 const bad=packet();bad.tables.fees[0].amount=Infinity;assert.throws(()=>validateSnapshot(bad,'school-1'),e=>e.code==='snapshot_type');
});
test('optimistic synchronization rejects a stale revision without changing records',async()=>{
 const {call}=await setup();const first=await call('snapshot.get',{schoolId:'school-1'});
 const updated=copy(first.packet);updated.tables.students[0].full_name='Updated child';
 assert.equal((await call('snapshot.put',{schoolId:'school-1',packet:updated,revision:first.revision})).revision,1);
 await rejects(()=>call('snapshot.put',{schoolId:'school-1',packet:first.packet,revision:first.revision}),409);
 assert.equal((await call('snapshot.get',{schoolId:'school-1'})).packet.tables.students[0].full_name,'Updated child');
});
test('invites are hashed, expire, are single recipient and revoke immediately',async()=>{
 const {store,call,advance}=await setup();const invite=await join(call,'parent','PARENT','parent-1');
 assert.ok(!JSON.stringify([...store.rows.values()]).includes(invite.code));
 await rejects(()=>call('invite.redeem',{code:invite.code},'other'),409,'invite_used');
 const read=await call('snapshot.get',{schoolId:'school-1'},'parent');assert.deepEqual(read.feed.students.map(s=>s.id),['student-1']);assert.ok(!JSON.stringify(read).includes('Hidden child'));assert.equal(read.packet,undefined);
 await call('member.revoke',{schoolId:'school-1',userId:'parent'});await rejects(()=>call('snapshot.get',{schoolId:'school-1'},'parent'),403);
 const expiring=await call('invite.create',{schoolId:'school-1',role:'PARENT',accountId:'parent-2'});advance(86400000*8);
 await rejects(()=>call('invite.redeem',{code:expiring.code},'other'),400,'invite_invalid');
});
test('parent payment reports affect only linked children and remain pending',async()=>{
 const {call}=await setup();await join(call,'parent','PARENT','parent-1');
 await rejects(()=>call('fee.report',{schoolId:'school-1',feeId:'fee-2'},'parent'),404);
 const result=await call('fee.report',{schoolId:'school-1',feeId:'fee-1'},'parent');assert.equal(result.status,'PENDING');
 assert.equal((await call('fee.report',{schoolId:'school-1',feeId:'fee-1'},'parent')).revision,result.revision);
 const data=(await call('snapshot.get',{schoolId:'school-1'}));assert.equal(data.packet.tables.fees[0].amount,10000);assert.equal(data.packet.tables.fees[1].status,'UNPAID');
 data.packet.tables.fees[0].status='LOCKED';data.packet.tables.fees[0].locked_at=1;await call('snapshot.put',{schoolId:'school-1',packet:data.packet,revision:data.revision});
 await rejects(()=>call('fee.report',{schoolId:'school-1',feeId:'fee-1'},'parent'),409,'fee_locked');
});
test('teacher attendance respects assignment, dates and stable record identity',async()=>{
 const {call}=await setup();await join(call,'teacher','TEACHER','teacher-1');
 const args={schoolId:'school-1',classId:'class-1',studentId:'student-1',date:'2026-11-21',status:'PRESENT'};
 await rejects(()=>call('attendance.record',{...args,classId:'class-2',studentId:'student-2'},'teacher'),403);
 await rejects(()=>call('attendance.record',{...args,date:'2026-02-30'},'teacher'),400);
 const first=await call('attendance.record',args,'teacher'), next=await call('attendance.record',{...args,status:'LATE'},'teacher');assert.equal(first.attendance.id,next.attendance.id);
 const snap=await call('snapshot.get',{schoolId:'school-1'});assert.equal(snap.packet.tables.attendance.length,1);snap.packet.tables.ustadhs.find(t=>t.id==='teacher-1').active=0;
 await call('snapshot.put',{schoolId:'school-1',packet:snap.packet,revision:snap.revision});await rejects(()=>call('attendance.record',args,'teacher'),403,'teacher_inactive');
});
test('in-app messages are scoped and idempotent; SMS requires explicit setup and consent',async()=>{
 const {call}=await setup();await join(call,'parent','PARENT','parent-1');
 const args={schoolId:'school-1',parentId:'parent-1',requestId:'message-1',text:'Please check the timetable.',delivery:'IN_APP'};
 const first=await call('message.send',args);const second=await call('message.send',args);assert.equal(first.id,second.id);
 assert.equal((await call('inbox',{schoolId:'school-1'},'parent')).messages.length,1);
 await rejects(()=>call('message.send',{...args,text:'different'}),409,'message_id_reused');
 await rejects(()=>call('message.send',{...args,requestId:'sms-1',delivery:'SMS',confirmedConsent:true}),503,'sms_setup_required');
 await rejects(()=>call('message.send',{...args,requestId:'no-head'},'parent'),403,'head_required');
});
test('ambiguous SMS submission is never silently sent again',async()=>{
 let calls=0;const {call}=await setup({configured:true,send:async()=>{calls++;throw new Error('provider connection lost');}});
 const args={schoolId:'school-1',parentId:'parent-1',requestId:'sms-ambiguous',text:'School reminder',delivery:'SMS',confirmedConsent:true};
 assert.equal((await call('message.send',args)).message.status,'UNKNOWN');await call('message.send',args);assert.equal(calls,1);
});
test('provider acceptance and actual delivery are separate states',async()=>{
 const {call}=await setup({configured:true,send:async()=>({id:'SM'+'1'.repeat(32)}),status:async()=> 'DELIVERED'});
 const result=await call('message.send',{schoolId:'school-1',parentId:'parent-1',requestId:'sms-ok',text:'School reminder',delivery:'SMS',confirmedConsent:true});assert.equal(result.message.status,'ACCEPTED');
 assert.equal((await call('message.status',{schoolId:'school-1',messageId:result.id})).message.status,'DELIVERED');
});
test('Appwrite compare-and-swap includes row and revision in the atomic update',async()=>{
 let captured;const api={call:async(...args)=>{captured=args;return {total:0,rows:[]};}};
 const store=new AppwriteStore(api,'madrassa','school-service');await rejects(()=>store.swap('row-1',3,{id:'row-1',kind:'school',tenant:'school-1',owner:'owner',revision:3,expires:0,json:{}}),409);
 assert.equal(captured[0],'PATCH');const filters=captured[2].queries.map(JSON.parse);assert.deepEqual(filters.map(x=>x.attribute),['$id','revision']);assert.deepEqual(filters[1].values,[3]);
});
test('transport blocks redirects, bounds responses and verifies identity using JWT',async()=>{
 let options;const api=new AppwriteTransport({endpoint:'https://fra.cloud.appwrite.io/v1',project:'madrassa',jwt:'test-jwt',fetcher:async(url,opts)=>{options=opts;return new Response(JSON.stringify(identities.parent),{status:200});}});
 assert.equal((await api.call('GET','/account')).$id,'parent');assert.equal(options.headers['X-Appwrite-JWT'],'test-jwt');assert.equal(options.headers['X-Appwrite-Key'],undefined);assert.equal(options.redirect,'error');
 assert.throws(()=>new AppwriteTransport({endpoint:'http://example.test',project:'madrassa'}));
});
test('Twilio adapter maps provider states without making any real request',async()=>{
 let captured;const provider=twilio({TWILIO_ACCOUNT_SID:'AC-test',TWILIO_AUTH_TOKEN:'unit-test-only',TWILIO_FROM:'+255700000000'},async(url,options)=>{captured={url,options};return new Response(JSON.stringify({sid:'SM'+'1'.repeat(32),status:options.method==='POST'?'queued':'delivered'}),{status:200});});
 const sent=await provider.send('+255700000004','Test fixture message');assert.equal(sent.id,'SM'+'1'.repeat(32));assert.equal(captured.options.method,'POST');assert.equal(new URLSearchParams(captured.options.body).get('To'),'+255700000004');
 assert.equal(await provider.status(sent.id),'DELIVERED');
});

test('cloud head recovery updates only the head credential and remains tenant-authorized',async()=>{
 const {call}=await setup();await join(call,'parent','PARENT','parent-1');
 const request={schoolId:'school-1',passwordHash:Buffer.alloc(32,2).toString('base64'),passwordSalt:Buffer.alloc(16,3).toString('base64')};
 await rejects(()=>call('head.password.reset',request,'parent'),403,'head_required');
 await call('head.password.reset',request);
 const result=await call('snapshot.get',{schoolId:'school-1'});
 assert.equal(result.packet.tables.credentials[0].password_hash,request.passwordHash);
 assert.equal(result.packet.tables.credentials[0].first_login,0);
 assert.equal(result.packet.tables.students[1].full_name,'Hidden child');
});
test('registration must use the verified owner email',async()=>{
 const store=new Store(),service=createSchoolService({store,identity:async()=>identities.owner});
 const registration=packet().tables.madrassas[0];registration.email='unverified@example.test';
 await rejects(()=>service({action:'school.submit',registration}),403,'registration_email_mismatch');assert.equal(store.rows.size,0);
});

test('locked fees cannot be silently rewritten or deleted by a full synchronization',async()=>{
 const {call}=await setup();let current=await call('snapshot.get',{schoolId:'school-1'});
 current.packet.tables.fees[0].status='LOCKED';current.packet.tables.fees[0].locked_at=1;
 await call('snapshot.put',{schoolId:'school-1',packet:current.packet,revision:current.revision});
 current=await call('snapshot.get',{schoolId:'school-1'});current.packet.tables.fees[0].amount=1;
 await rejects(()=>call('snapshot.put',{schoolId:'school-1',packet:current.packet,revision:current.revision}),409,'fee_locked');
 current.packet.tables.fees.shift();await rejects(()=>call('snapshot.put',{schoolId:'school-1',packet:current.packet,revision:current.revision}),409,'fee_locked');
});
test('snapshot imports reject duplicate attendance identities and negative fees',()=>{
 const data=packet();data.tables.fees[0].amount=-1;assert.throws(()=>validateSnapshot(data,'school-1'),e=>e.code==='fee_invalid');
 const second=packet();second.tables.attendance=[{id:'a-1',student_id:'student-1',class_id:'class-1',date:'2026-11-21',status:'PRESENT',note:null,recorded_by:'teacher-1'},
 {id:'a-2',student_id:'student-1',class_id:'class-1',date:'2026-11-21',status:'LATE',note:null,recorded_by:'teacher-1'}];
 assert.throws(()=>validateSnapshot(second,'school-1'),e=>e.code==='attendance_invalid');
});

test('bulk queue validates recipients and role, pauses, resumes and persists results',async()=>{
 const {call}=await setup();const args={schoolId:'school-1',requestId:'group-1',parentIds:['parent-1','parent-2'],text:'Meeting after class.',delivery:'IN_APP'};
 await rejects(()=>call('bulk.create',args,'other'),403);
 await rejects(()=>call('bulk.create',{...args,parentIds:['parent-1','parent-1']}),400,'bulk_recipients');
 await rejects(()=>call('bulk.create',{...args,parentIds:['foreign-parent']}),400,'message_recipient');
 const created=await call('bulk.create',args);assert.equal((await call('bulk.create',args)).id,created.id);
 await rejects(()=>call('bulk.create',{...args,text:'Changed'}),409,'message_id_reused');
 const action={schoolId:'school-1',jobId:created.id};await call('bulk.pause',action);
 assert.equal((await call('bulk.next',action)).next,0);await call('bulk.resume',action);
 const first=await call('bulk.next',action);assert.equal(first.next,1);assert.equal(first.results[0].status,'AVAILABLE');
 const done=await call('bulk.next',action);assert.equal(done.status,'COMPLETED');assert.equal(done.next,2);
 assert.equal((await call('bulk.next',action)).results.length,2);assert.equal((await call('bulk.list',{schoolId:'school-1'})).jobs.length,1);
});
test('bulk SMS claims prevent concurrent submission and never resend ambiguous acceptance',async()=>{
 let sendCount=0,release;const blocked=new Promise(resolve=>release=resolve);
 const {call}=await setup({configured:true,send:async()=>{sendCount++;await blocked;throw Error('Lost provider response');}});
 const job=await call('bulk.create',{schoolId:'school-1',requestId:'sms-group',parentIds:['parent-1'],text:'Class reminder',delivery:'SMS',confirmedConsent:true});
 const args={schoolId:'school-1',jobId:job.id};const running=call('bulk.next',args);
 while(sendCount===0)await new Promise(resolve=>setImmediate(resolve));
 const concurrent=await call('bulk.next',args);assert.equal(concurrent.next,0);assert.equal(concurrent.status,'PROCESSING');
 release();const completed=await running;assert.equal(completed.results[0].status,'UNKNOWN');
 await call('bulk.next',args);assert.equal(sendCount,1);
});
test('expired queue claim recovers without resending a persisted message',async()=>{
 let count=0;const {call,store}=await setup({configured:true,send:async()=>({id:'provider-'+(++count)})});
 const job=await call('bulk.create',{schoolId:'school-1',requestId:'expired',parentIds:['parent-1'],text:'Reminder',delivery:'SMS',confirmedConsent:true});
 await call('message.send',{schoolId:'school-1',parentId:'parent-1',requestId:'expired-0',text:'Reminder',delivery:'SMS',confirmedConsent:true});
 const row=await store.get(job.id);row.json.processing={index:0,startedAt:0};await store.swap(row.id,row.revision,row);
 const result=await call('bulk.next',{schoolId:'school-1',jobId:job.id});assert.equal(result.next,1);assert.equal(count,1);
});
test('background queue processes as its verified owner and pauses suspended schools',async()=>{
 const {processQueued}=await import('../queue.mjs');const {store,call}=await setup();
 const job=await call('bulk.create',{schoolId:'school-1',requestId:'background',parentIds:['parent-1','parent-2'],text:'Notice',delivery:'IN_APP'});
 await processQueued({store,resolveUser:async id=>identities[id],sms:{configured:false}});
 assert.equal((await call('bulk.status',{schoolId:'school-1',jobId:job.id})).next,1);
 const school=(await store.list('school'))[0];await call('admin.review',{schoolId:'school-1',status:'SUSPENDED',reason:'Access suspended for review',revision:school.revision},'admin');
 await processQueued({store,resolveUser:async id=>identities[id],sms:{configured:false}});
 assert.equal((await store.get(job.id)).kind,'bulk_paused');assert.equal((await store.list('message')).length,1);
});
test('scheduled worker requires a live matching server execution, not a forged header',async()=>{
 const {verifyScheduled}=await import('../scheduled-proof.mjs');const now=Date.now();
 const req={headers:{'x-appwrite-trigger':'schedule','x-appwrite-execution-id':'exec-1'}};
 let record={$id:'exec-1',resourceId:'school-service',trigger:'schedule',status:'processing',$createdAt:new Date(now-500).toISOString()};
 const api={call:async(method,path)=>{assert.equal(method,'GET');assert.equal(path,'/functions/school-service/executions/exec-1');return record;}};
 const options={functionId:'school-service',now:()=>now};await verifyScheduled(req,api,options);
 for(const change of [{trigger:'http'},{status:'completed'},{$id:'another-execution'},{resourceId:'other-function'},{$createdAt:new Date(now-121000).toISOString()}]){
  const original=record;record={...record,...change};await rejects(()=>verifyScheduled(req,api,options),401);record=original;
 }
 await rejects(()=>verifyScheduled({headers:{'x-appwrite-trigger':'schedule'}},api,options),401);
});

test('school SMS flow preserves Keltap acceptance without inventing a receipt ID',async()=>{
 const {keltap}=await import('../keltap.mjs');
 let sends=0;
 const provider=keltap({KELTAP_API_KEY:'fake',KELTAP_SENDER_NAME:'EDUNOOR'},async()=>{
  sends++;return Response.json({success:true,data:null},{status:201});
 });
 const {call}=await setup(provider);
 const schoolId='school-1';
 const job=await call('bulk.create',{schoolId,requestId:'keltap-job',parentIds:['parent-1'],text:'School notice',delivery:'SMS',confirmedConsent:true});
 const result=await call('bulk.next',{schoolId,jobId:job.id});
 assert.equal(result.results[0].status,'ACCEPTED');
 const receipt=await call('message.status',{schoolId,messageId:result.results[0].messageId});
 assert.equal(receipt.message.provider,'keltap');
 assert.equal(receipt.message.providerId,null);
 assert.equal(receipt.message.status,'ACCEPTED');
 await call('bulk.next',{schoolId,jobId:job.id});
 assert.equal(sends,1);
});

test('Ustadh messages resolve the assigned student’s guardian on the server', async () => {
 const {call}=await setup();
 await join(call,'teacher','TEACHER','teacher-1');
 await join(call,'parent','PARENT','parent-1');
 const args={schoolId:'school-1',studentId:'student-1',parentId:'parent-2',
   text:'Class notice',delivery:'IN_APP',requestId:'notice'};
 await rejects(()=>call('message.send',{...args,studentId:'student-2'},'teacher'),403,'class_access_denied');
 const result=await call('message.send',args,'teacher');
 assert.equal(result.message.parentId,'parent-1');
 assert.equal((await call('inbox',{schoolId:'school-1'},'parent')).messages.length,1);
});

test('Brevo email is scoped to verified active teaching staff and deduplicated', async () => {
 const {brevo}=await import('../brevo.mjs');
 let sends=0;
 const email=brevo({BREVO_API_KEY:'fixture-key',BREVO_SENDER_EMAIL:'school@example.test'},async(url,request)=>{
  assert.equal(url,'https://api.brevo.com/v3/smtp/email');
  assert.equal(request.headers['api-key'],'fixture-key');
  assert.deepEqual(JSON.parse(request.body).to,[{email:'teacher@example.test'}]);
  sends++;
  return Response.json({messageId:'fixture-id'},{status:201});
 });
 const {call}=await setup(undefined,{email,resolveUser:async id=>identities[id]});
 await join(call,'teacher','TEACHER','teacher-1');
 await join(call,'parent','PARENT','parent-1');
 const args={schoolId:'school-1',recipientId:'teacher',subject:'Briefing',text:'Please read the schedule.',requestId:'email1'};
 await rejects(()=>call('staff.email.send',args,'teacher'),403,'head_required');
 await rejects(()=>call('staff.email.send',{...args,recipientId:'parent'}),403,'teacher_required');
 assert.equal((await call('staff.email.send',args)).status,'ACCEPTED');
 assert.equal((await call('staff.email.send',args)).status,'ACCEPTED');
 assert.equal(sends,1);
 const history=await call('staff.email.list',{schoolId:'school-1'});
 assert.equal(history.results.length,1);
 assert.equal(history.results[0].providerId,'fixture-id');
});
