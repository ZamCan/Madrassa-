import { createHash, randomBytes, randomUUID } from 'node:crypto';
import schema from './native-schema.json' with { type: 'json' };

export class ServiceError extends Error {
  constructor(status, code) { super(code); this.status=status; this.code=code; }
}
const fail=(status,code)=>{ throw new ServiceError(status,code); };
const hash=value=>createHash('sha256').update(value).digest('hex');
const rowId=(kind,value)=>kind+'_'+hash(value).slice(0,24);
const clone=value=>JSON.parse(JSON.stringify(value));
const text=(value,max=256)=>typeof value==='string' && value.trim().length>0 && value.length<=max ? value.trim() : fail(400,'invalid_text');
const validId=value=>/^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$/.test(text(value,128)) ? value : fail(400,'invalid_id');
const keys=value=>Object.keys(value??{}).sort().join('|');
const bounded=value=>{ const raw=JSON.stringify(value); if (Buffer.byteLength(raw)>1_500_000) fail(413,'payload_too_large'); return raw; };
const foreign=(sets,target,value,optional=false)=>{
  if (optional && (value===null || value==='')) return;
  if (!sets[target]?.has(value)) fail(400,'foreign_relation');
};
const relations=[
 ['class_groups','teacher_id','ustadhs',true],['students','parent_id','parents',true],['students','class_id','class_groups'],
 ['parent_student_links','parent_id','parents'],['parent_student_links','student_id','students'],
 ['student_programmes','student_id','students'],['student_programmes','programme_id','programmes'],
 ['courses','programme_id','programmes'],['academic_units','course_id','courses'],['lessons','unit_id','academic_units'],
 ['learning_materials','programme_id','programmes'],['assignments','programme_id','programmes'],
 ['assignments','course_id','courses',true],['assignments','unit_id','academic_units',true],['assignments','lesson_id','lessons',true],
 ['assessments','student_id','students'],['assessments','assignment_id','assignments'],['assessments','programme_id','programmes',true],
 ['learning_progress','lesson_id','lessons'],['attendance','student_id','students'],['attendance','class_id','class_groups'],
 ['fees','student_id','students'],['student_group_members','group_id','student_groups'],['student_group_members','student_id','students']
];
export function validateSnapshot(packet,schoolId) {
  bounded(packet);
  if (packet?.format!=='edunoor-school' || packet.version!==1 || packet.database_version!==schema.version
      || packet.school_id!==schoolId || keys(packet.tables)!==keys(schema.tables)) fail(400,'snapshot_format');
  const sets={}; let count=0;
  for (const [table,columns] of Object.entries(schema.tables)) {
    const rows=packet.tables[table]; if (!Array.isArray(rows) || (count+=rows.length)>100000) fail(400,'snapshot_rows');
    sets[table]=new Set();
    for (const row of rows) {
      if (keys(row)!==keys(columns)) fail(400,'snapshot_columns');
      for (const [name,column] of Object.entries(columns)) {
        const value=row[name];
        if (value===null) { if (column.required) fail(400,'required_value'); continue; }
        if (column.type.includes('TEXT') ? typeof value!=='string' :
            typeof value!=='number' || !Number.isFinite(value) || (column.type.includes('INTEGER') && !Number.isSafeInteger(value))) fail(400,'snapshot_type');
      }
      if ('id' in row) { validId(row.id); if (sets[table].has(row.id)) fail(400,'duplicate_id'); sets[table].add(row.id); }
      if ('madrassa_id' in row && row.madrassa_id!==null && row.madrassa_id!==schoolId) fail(403,'foreign_tenant');
    }
  }
  const tables=packet.tables, root=tables.madrassas[0];
  if (tables.madrassas.length!==1 || root.id!==schoolId || root.approval_status!=='ACTIVE') fail(400,'school_identity');
  const head=tables.ustadhs.find(u=>u.id===root.head_ustadh_id && u.active===1 && u.head_ustadh===1);
  if (!head) fail(400,'head_identity');
  for (const [table,column,target,optional] of relations) for (const row of tables[table]) foreign(sets,target,row[column],optional);
  for (const row of tables.learning_progress) if (!sets.students.has(row.learner_id) && !sets.ustadhs.has(row.learner_id)) fail(400,'learner_identity');
  const attendanceKeys=new Set();
  for(const row of tables.attendance){
    const date=new Date(row.date+'T00:00:00Z'), key=JSON.stringify([row.student_id,row.class_id,row.date]);
    if(!/^\d{4}-\d{2}-\d{2}$/.test(row.date)||!Number.isFinite(date.getTime())||date.toISOString().slice(0,10)!==row.date
        || !['PRESENT','ABSENT','LATE','EXCUSED'].includes(row.status)||attendanceKeys.has(key))fail(400,'attendance_invalid');
    attendanceKeys.add(key);
  }
  for(const row of tables.fees)if(row.amount<0 || !['UNPAID','PENDING','CONFIRMED','PAID','OVERDUE','CANCELLED','LOCKED'].includes(row.status))fail(400,'fee_invalid');
  for(const row of tables.content_shares){
    const content={LESSON:'lessons',MATERIAL:'learning_materials',ASSIGNMENT:'assignments'}[row.content_type];
    if(!content)fail(400,'content_type');foreign(sets,content,row.content_id);
    if(row.scope==='STUDENT')foreign(sets,'students',row.target_id);
    else if(row.scope==='GROUP')foreign(sets,'student_groups',row.target_id);
    else if(row.scope!=='MADRASSA')fail(400,'content_scope');
  }
  let headCredential=false;
  for (const row of tables.credentials) {
    if (!['PARENT','USTADH'].includes(row.role)) fail(400,'credential_role');
    foreign(sets,row.role==='PARENT'?'parents':'ustadhs',row.account_id);
    if (!/^[A-Za-z0-9+/]{43}=$/.test(row.password_hash) || !/^[A-Za-z0-9+/]{22}==$/.test(row.password_salt)) fail(400,'credential_encoding');
    if (row.role==='USTADH' && row.account_id===head.id && row.active===1) headCredential=true;
  }
  if (!headCredential) fail(400,'head_credential');
  return packet;
}

export function createSchoolService({store,identity,sms,lookupSms,email,resolveUser,now=Date.now,code=()=>randomBytes(24).toString('base64url')}) {
  const getSchool=async school=>{
    const row=await store.get(rowId('school',validId(school))); if (!row || row.kind!=='school') fail(404,'school_not_found'); return row;
  };
  const membership=async (school,user)=>{
    const tenant=await getSchool(school);
    if (tenant.json.status!=='APPROVED') fail(403,'school_not_approved');
    if (tenant.owner===user.$id) return {role:'HEAD',accountId:null,tenant};
    const member=await store.get(rowId('member',school+'|'+user.$id));
    if (!member || member.kind!=='member' || !member.json.active || member.tenant!==school) fail(403,'school_access_denied');
    return {...member.json,tenant};
  };
  const head=async(school,user)=>{ const member=await membership(school,user); if (member.role!=='HEAD') fail(403,'head_required'); return member; };
  const snapshot=async school=>{ const row=await store.get(rowId('snapshot',school)); if (!row) fail(404,'snapshot_not_uploaded'); return row; };
  const commit=async(row,packet)=>{
    validateSnapshot(packet,row.tenant);
    return store.swap(row.id,row.revision,{...row,json:packet});
  };
  return async function handle(request,context) {
    bounded(request);
    const user=await identity(context);
    if (!user || !user.status || !user.emailVerification) fail(401,'verified_account_required');
    const action=text(request.action,48), school=request.schoolId;
    switch (action) {
      case 'account': {
        const own=await store.list('school',null,user.$id);
        const memberships=await store.list('member',null,user.$id);
        return {user:{id:user.$id,email:user.email,name:user.name,admin:(user.labels??[]).includes('madrassa-admin')},
          schools:own.map(s=>({id:s.tenant,name:s.json.registration.name,status:s.json.status,role:'HEAD'})),
          memberships:memberships.filter(m=>m.json.active).map(m=>({schoolId:m.tenant,...m.json}))};
      }
      case 'school.submit': {
        const registration=clone(request.registration); validId(registration?.id);
        if (!/^\+[1-9][0-9]{7,14}$/.test(registration.phone??'')) fail(400,'school_phone');
        text(registration.name,256);text(registration.email,256);
        if (registration.email.trim().toLowerCase()!==String(user.email).toLowerCase()) fail(403,'registration_email_mismatch');
        const id=rowId('school',registration.id), existing=await store.get(id);
        if (existing) {
          if (existing.owner!==user.$id) fail(409,'school_id_conflict');
          if (existing.json.status==='REJECTED') {
            const updated=await store.swap(id,existing.revision,{...existing,json:{...existing.json,status:'PENDING',registration,submittedAt:now(),reason:''}});
            return {status:updated.json.status,schoolId:updated.tenant};
          }
          return {status:existing.json.status,schoolId:existing.tenant};
        }
        // Approval is server controlled, never copied from a local ACTIVE flag.
        const row={id,kind:'school',tenant:registration.id,owner:user.$id,revision:0,expires:0,
          json:{status:'PENDING',registration,submittedAt:now(),approvedAt:0,reviewedBy:null,reason:''}};
        await store.create(row); return {status:'PENDING',schoolId:row.tenant};
      }
      case 'school.status': {
        const row=await getSchool(school);
        if (row.owner!==user.$id && !(user.labels??[]).includes('madrassa-admin')) fail(403,'school_access_denied');
        return {schoolId:school,name:row.json.registration.name,phone:row.json.registration.phone,email:row.json.registration.email,status:row.json.status,reason:row.json.reason,revision:row.revision};
      }
      case 'admin.schools': {
        if (!(user.labels??[]).includes('madrassa-admin')) fail(403,'admin_required');
        return {schools:(await store.list('school')).map(row=>({schoolId:row.tenant,owner:row.owner,revision:row.revision,...row.json}))};
      }
      case 'admin.review': {
        if (!(user.labels??[]).includes('madrassa-admin')) fail(403,'admin_required');
        if (!['APPROVED','REJECTED','SUSPENDED'].includes(request.status)) fail(400,'review_status');
        const row=await getSchool(school);
        if (row.owner===user.$id) fail(403,'independent_review_required');
        const reason=request.status==='APPROVED'?'':text(request.reason,1000);
        const updated=await store.swap(row.id,request.revision,{...row,json:{...row.json,status:request.status,
          reason,reviewedBy:user.$id,approvedAt:request.status==='APPROVED'?now():row.json.approvedAt}});
        return {status:updated.json.status,revision:updated.revision};
      }
      case 'snapshot.get': {
        const member=await membership(school,user), row=await snapshot(school);
        if (member.role==='HEAD') return {revision:row.revision,packet:row.json,role:'HEAD'};
        return {revision:row.revision,feed:feed(row.json,member),role:member.role};
      }
      case 'snapshot.put': {
        const member=await head(school,user), packet=validateSnapshot(request.packet,school);
        const root=packet.tables.madrassas[0], approved=member.tenant.json.registration;
        if (root.phone!==approved.phone || root.name!==approved.name || root.email.toLowerCase()!==approved.email.toLowerCase()) fail(409,'approved_identity_changed');
        const id=rowId('snapshot',school), previous=await store.get(id);
        if (!previous) {
          if (request.revision!==-1) fail(409,'snapshot_revision');
          const row={id,kind:'snapshot',tenant:school,owner:user.$id,revision:0,expires:0,json:packet};
          await store.create(row);return {revision:0};
        }
        for(const old of previous.json.tables.fees){
          if(old.status==='LOCKED' || old.locked_at>0){
            const current=packet.tables.fees.find(f=>f.id===old.id);
            if(!current || Object.keys(old).some(key=>old[key]!==current[key]))fail(409,'fee_locked');
          }
        }
        const updated=await store.swap(id,request.revision,{...previous,json:packet});return {revision:updated.revision};
      }
      case 'head.password.reset': {
        await head(school,user);
        if (!/^[A-Za-z0-9+/]{43}=$/.test(request.passwordHash??'') || !/^[A-Za-z0-9+/]{22}==$/.test(request.passwordSalt??'')) fail(400,'credential_encoding');
        const row=await snapshot(school), packet=clone(row.json), headId=packet.tables.madrassas[0].head_ustadh_id;
        const credential=packet.tables.credentials.find(c=>c.account_id===headId && c.role==='USTADH' && c.active===1);
        if (!credential) fail(400,'head_credential');
        credential.password_hash=request.passwordHash;credential.password_salt=request.passwordSalt;credential.first_login=0;credential.updated_at=now();
        const updated=await commit(row,packet);return {revision:updated.revision};
      }
      case 'invite.create': {
        await head(school,user); const snap=await snapshot(school);
        if (!['PARENT','TEACHER'].includes(request.role)) fail(400,'invite_role');
        const rows=request.role==='PARENT'?snap.json.tables.parents:snap.json.tables.ustadhs;
        const account=rows.find(r=>r.id===request.accountId && r.active===1);
        if (!account || account.head_ustadh===1) fail(400,'invite_account');
        const invitation=code();
        await store.create({id:rowId('invite',invitation),kind:'invite',tenant:school,owner:user.$id,revision:0,expires:now()+86400000*7,
          json:{role:request.role,accountId:account.id,consumedBy:null}});
        return {code:invitation,expiresAt:now()+86400000*7};
      }
      case 'invite.redeem': {
        const row=await store.get(rowId('invite',text(request.code,128)));
        if (!row || row.kind!=='invite' || row.expires<=now()) fail(400,'invite_invalid');
        const schoolRow=await getSchool(row.tenant);
        if (schoolRow.json.status!=='APPROVED' || schoolRow.owner===user.$id) fail(403,'invite_invalid');
        if (row.json.consumedBy && row.json.consumedBy!==user.$id) fail(409,'invite_used');
        if (!row.json.consumedBy) await store.swap(row.id,row.revision,{...row,json:{...row.json,consumedBy:user.$id}});
        const id=rowId('member',row.tenant+'|'+user.$id), previous=await store.get(id);
        const data={id,kind:'member',tenant:row.tenant,owner:user.$id,revision:0,expires:0,
          json:{role:row.json.role,accountId:row.json.accountId,active:true}};
        if (previous) {
          if (previous.json.accountId!==row.json.accountId || previous.json.role!==row.json.role) fail(409,'membership_exists');
          if (!previous.json.active) await store.swap(id,previous.revision,{...previous,json:data.json});
        } else await store.create(data);
        return {schoolId:row.tenant,...data.json};
      }
      case 'member.list': {
        await head(school,user);return {members:(await store.list('member',school)).map(r=>({userId:r.owner,...r.json}))};
      }
      case 'member.revoke': {
        await head(school,user); const id=rowId('member',school+'|'+text(request.userId,128)), row=await store.get(id);
        if (!row || row.tenant!==school) fail(404,'member_not_found');
        await store.swap(id,row.revision,{...row,json:{...row.json,active:false}});return {revoked:true};
      }
      case 'fee.report': {
        const member=await membership(school,user);
        if (member.role!=='PARENT') fail(403,'parent_required');
        const row=await snapshot(school), packet=clone(row.json), allowed=feed(packet,member).students.map(s=>s.id);
        const fee=packet.tables.fees.find(f=>f.id===request.feeId && allowed.includes(f.student_id));
        if (!fee) fail(404,'fee_not_found');
        if (fee.status==='PENDING' && fee.submitted_by===member.accountId) return {status:'PENDING',revision:row.revision};
        if (!['UNPAID','OVERDUE'].includes(fee.status) || fee.locked_at>0) fail(409,'fee_locked');
        fee.status='PENDING';fee.submitted_at=now();fee.submitted_by=member.accountId;
        const updated=await commit(row,packet); return {status:'PENDING',revision:updated.revision};
      }
      case 'attendance.record': {
        const member=await membership(school,user);
        if (!['HEAD','TEACHER'].includes(member.role)) fail(403,'teacher_required');
        const row=await snapshot(school), packet=clone(row.json);
        if (member.role==='TEACHER') feed(packet,member);
        const group=packet.tables.class_groups.find(c=>c.id===request.classId && c.active===1);
        if (!group || (member.role==='TEACHER' && group.teacher_id!==member.accountId)) fail(403,'class_access_denied');
        const student=packet.tables.students.find(s=>s.id===request.studentId && s.class_id===group.id && s.active===1);
        const date=text(request.date,10);
        const parsedDate=new Date(date+'T00:00:00Z');
        if (!student || !/^\d{4}-\d{2}-\d{2}$/.test(date) || !Number.isFinite(parsedDate.getTime()) || parsedDate.toISOString().slice(0,10)!==date
            || !['PRESENT','ABSENT','LATE','EXCUSED'].includes(request.status)) fail(400,'attendance_invalid');
        let attendance=packet.tables.attendance.find(a=>a.class_id===group.id && a.student_id===student.id && a.date===date);
        if (!attendance) { attendance={id:randomUUID(),student_id:student.id,class_id:group.id,date,status:request.status,note:null,recorded_by:null};packet.tables.attendance.push(attendance); }
        attendance.status=request.status;attendance.note=typeof request.note==='string'?request.note.slice(0,1000):null;
        attendance.recorded_by=member.accountId??packet.tables.madrassas[0].head_ustadh_id;
        const updated=await commit(row,packet);return {revision:updated.revision,attendance};
      }
      case 'bulk.create': {
        await head(school,user);const snap=(await snapshot(school)).json;
        const parentIds=request.parentIds;
        if(!Array.isArray(parentIds)||parentIds.length===0||parentIds.length>100||new Set(parentIds).size!==parentIds.length)fail(400,'bulk_recipients');
        if(!['IN_APP','SMS'].includes(request.delivery))fail(400,'message_delivery');
        for(const id of parentIds)if(!snap.tables.parents.some(p=>p.id===id&&p.active===1))fail(400,'message_recipient');
        if(request.delivery==='SMS'&&(request.confirmedConsent!==true||!sms?.configured))fail(503,'sms_setup_required');
        const message=text(request.text,1600),requestId=text(request.requestId,100);validId(requestId);
        const id=rowId('bulk',school+'|'+requestId),old=await store.get(id);
        if(old){if(old.json.text!==message||old.json.delivery!==request.delivery||JSON.stringify(old.json.parentIds)!==JSON.stringify(parentIds))fail(409,'message_id_reused');return {id,...old.json};}
        const row={id,kind:'bulk_pending',tenant:school,owner:user.$id,revision:0,expires:0,json:{requestId,text:message,parentIds,
          delivery:request.delivery,confirmedConsent:request.confirmedConsent===true,status:'QUEUED',next:0,processing:null,results:[],createdAt:now()}};
        await store.create(row);return {id,...row.json};
      }
      case 'bulk.list': {
        await head(school,user);
        const groups=await Promise.all(['bulk_pending','bulk_paused','bulk_done'].map(kind=>store.list(kind,school)));
        return {jobs:groups.flat().map(row=>({id:row.id,...row.json})).sort((a,b)=>b.createdAt-a.createdAt)};
      }
      case 'bulk.status':case 'bulk.pause':case 'bulk.resume':case 'bulk.next': {
        await head(school,user);const row=await store.get(validId(request.jobId));
        if(!row||!['bulk_pending','bulk_paused','bulk_done'].includes(row.kind)||row.tenant!==school)fail(404,'bulk_not_found');
        if(action==='bulk.status')return {id:row.id,...row.json};
        if(action==='bulk.pause'||action==='bulk.resume'){
          if(row.kind==='bulk_done')return {id:row.id,...row.json};
          const updated=await store.swap(row.id,row.revision,{...row,kind:action==='bulk.pause'?'bulk_paused':'bulk_pending',
            json:{...row.json,status:action==='bulk.pause'?'PAUSED':'QUEUED'}});
          return {id:updated.id,...updated.json};
        }
        if(row.kind!=='bulk_pending'||row.json.processing&&now()-row.json.processing.startedAt<120000)return {id:row.id,...row.json};
        if(row.json.next>=row.json.parentIds.length){const updated=await store.swap(row.id,row.revision,{...row,kind:'bulk_done',json:{...row.json,status:'COMPLETED'}});return {id:updated.id,...updated.json};}
        const index=row.json.next;
        const claimed=await store.swap(row.id,row.revision,{...row,json:{...row.json,status:'PROCESSING',processing:{index,startedAt:now()}}});
        let result;
        try{
          const sent=await handle({action:'message.send',schoolId:school,parentId:claimed.json.parentIds[index],requestId:claimed.json.requestId+'-'+index,
            text:claimed.json.text,delivery:claimed.json.delivery,confirmedConsent:claimed.json.confirmedConsent},context);
          result={parentId:claimed.json.parentIds[index],messageId:sent.id,status:sent.message.status==='SUBMITTING'?'UNKNOWN':sent.message.status};
        }catch(error){
          if(error instanceof ServiceError&&(error.status===401||error.status===403||error.code==='sms_setup_required')){
            const current=await store.get(row.id);const paused=await store.swap(row.id,current.revision,{...current,kind:'bulk_paused',json:{...current.json,status:'PAUSED',processing:null}});
            return {id:paused.id,...paused.json};
          }
          result={parentId:claimed.json.parentIds[index],status:error instanceof ServiceError&&error.status<500?'FAILED':'UNKNOWN'};
        }
        for(let attempt=0;attempt<3;attempt++){
          const current=await store.get(row.id);
          if(current.json.next!==index)return {id:current.id,...current.json};
          const next=index+1,done=next>=current.json.parentIds.length,paused=current.kind==='bulk_paused';
          try{
            const updated=await store.swap(current.id,current.revision,{...current,kind:done?'bulk_done':paused?'bulk_paused':'bulk_pending',
              json:{...current.json,next,processing:null,results:[...current.json.results,result],status:done?'COMPLETED':paused?'PAUSED':'QUEUED'}});
            return {id:updated.id,...updated.json};
          }catch(error){if(!(error instanceof ServiceError)||error.status!==409)throw error;}
        }
        fail(409,'revision_conflict');
      }
      case 'staff.email.list': {
        await head(school,user);
        return {results:(await store.list('staff_email',school)).map(row=>({id:row.id,...row.json}))};
      }
      case 'staff.email.send': {
        await head(school,user);
        if (!email?.configured || !resolveUser) fail(503,'email_setup_required');
        const snap=await snapshot(school);
        const recipientId=validId(request.recipientId);
        const member=await store.get(rowId('member',school+'|'+recipientId));
        if (!member || member.kind!=='member' || member.tenant!==school || !member.json.active || member.json.role!=='TEACHER'
            || !snap.json.tables.ustadhs.some(t=>t.id===member.json.accountId && t.active===1 && t.head_ustadh!==1)) fail(403,'teacher_required');
        const recipient=await resolveUser(recipientId);
        if (recipient?.$id!==recipientId || recipient.status!==true || recipient.emailVerification!==true
            || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(recipient.email??'')) fail(409,'recipient_email_unverified');
        const subject=text(request.subject,120), message=text(request.text,1600);
        if (/[\r\n]/.test(subject)) fail(400,'invalid_text');
        const id=rowId('email',school+'|'+validId(request.requestId));
        const previous=await store.get(id);
        if (previous) {
          if (previous.json.subject!==subject || previous.json.text!==message || previous.json.recipientId!==recipientId) fail(409,'message_id_reused');
          return {id,status:previous.json.status};
        }
        const row={id,kind:'staff_email',tenant:school,owner:user.$id,revision:0,expires:0,
          json:{recipientId,subject,text:message,status:'SUBMITTING',createdAt:now()}};
        await store.create(row);
        try {
          row.json.providerId=await email.send(recipient.email,subject,message);
          row.json.status='ACCEPTED';
        } catch (error) {
          row.json.status=error?.code==='email_provider_rejected'?'FAILED':'UNKNOWN';
        }
        await store.swap(id,0,row);
        return {id,status:row.json.status};
      }
      case 'message.send': {
        const member=await membership(school,user);
        const packet=(await snapshot(school)).json;
        let parentId=request.parentId;
        if (member.role==='TEACHER') {
          const allowed=feed(packet,member).students.some(s=>s.id===request.studentId);
          if (!allowed) fail(403,'class_access_denied');
          parentId=packet.tables.students.find(s=>s.id===request.studentId)?.parent_id;
        } else if (member.role!=='HEAD') fail(403,'head_required');
        const parent=packet.tables.parents.find(p=>p.id===parentId && p.active===1);
        if (!parent || !['IN_APP','SMS'].includes(request.delivery)) fail(400,'message_recipient');
        const body=text(request.text,1600), requestId=validId(request.requestId);
        const id=rowId('message',school+'|'+(member.role==='TEACHER'?user.$id+'|':'')+requestId);
        const previous=await store.get(id);
        if (previous) {
          if (previous.json.parentId!==parent.id || previous.json.text!==body || previous.json.delivery!==request.delivery) fail(409,'message_id_reused');
          return {message:previous.json,id};
        }
        if (request.delivery==='SMS' && (request.confirmedConsent!==true || !sms?.configured)) fail(503,'sms_setup_required');
        const row={id,kind:'message',tenant:school,owner:parent.id,revision:0,expires:0,
          json:{parentId:parent.id,text:body,delivery:request.delivery,status:request.delivery==='IN_APP'?'AVAILABLE':'SUBMITTING',createdAt:now(),providerId:null,provider:request.delivery==='SMS'?(sms.name??null):null}};
        await store.create(row);
        if (request.delivery==='SMS') {
          try {
            const result=await sms.send(parent.phone,body,id);
            row.json.status='ACCEPTED';row.json.providerId=result.id??null;
          } catch (error) {
            row.json.status=['sms_provider_rejected','sms_recipient_invalid'].includes(error?.code)?'FAILED':'UNKNOWN';
          }
          // Never automatically resend an ambiguous provider submission.
          await store.swap(id,0,row);
        }
        return {message:row.json,id};
      }
      case 'message.list': {
        await head(school,user);return {messages:(await store.list('message',school)).map(r=>({id:r.id,...r.json}))};
      }
      case 'message.status': {
        await head(school,user);const row=await store.get(validId(request.messageId));
        if (!row || row.kind!=='message' || row.tenant!==school) fail(404,'message_not_found');
        const provider=lookupSms?lookupSms(row.json.provider??'twilio'):sms;
        if (row.json.delivery==='SMS' && row.json.providerId && provider?.configured && provider.status) {
          const status=await provider.status(row.json.providerId);
          const updated=await store.swap(row.id,row.revision,{...row,json:{...row.json,status}});return {message:updated.json,id:row.id};
        }
        return {message:row.json,id:row.id};
      }
      case 'inbox': {
        const member=await membership(school,user);
        if (member.role!=='PARENT') fail(403,'parent_required');
        // Re-evaluate the current snapshot too: archived/deleted parents lose access immediately.
        feed((await snapshot(school)).json,member);
        return {messages:(await store.list('message',school,member.accountId)).map(r=>({id:r.id,...r.json}))};
      }
      default:fail(404,'unknown_action');
    }
  };
}

export function feed(packet,member) {
  const t=packet.tables;
  if (member.role==='PARENT' && !t.parents.some(p=>p.id===member.accountId && p.active===1)) fail(403,'parent_inactive');
  if (member.role==='TEACHER' && !t.ustadhs.some(u=>u.id===member.accountId && u.active===1 && u.head_ustadh!==1)) fail(403,'teacher_inactive');
  const classIds=new Set(t.class_groups.filter(c=>c.active===1 && c.teacher_id===member.accountId).map(c=>c.id));
  const linked=new Set(t.parent_student_links.filter(l=>l.parent_id===member.accountId).map(l=>l.student_id));
  const students=t.students.filter(s=>s.active===1 && (member.role==='PARENT'?(s.parent_id===member.accountId || linked.has(s.id)):classIds.has(s.class_id)));
  return {school:{id:t.madrassas[0].id,name:t.madrassas[0].name,phone:t.madrassas[0].phone,email:t.madrassas[0].email},
    classes:t.class_groups.filter(c=>students.some(s=>s.class_id===c.id)),
    students:students.map(s=>({id:s.id,full_name:s.full_name,class_id:s.class_id,quran_level:s.quran_level,hifz_level:s.hifz_level,
      fees:t.fees.filter(f=>f.student_id===s.id),attendance:t.attendance.filter(a=>a.student_id===s.id),
      assessments:t.assessments.filter(a=>a.student_id===s.id),progress:t.learning_progress.filter(p=>p.learner_id===s.id)}))};
}
