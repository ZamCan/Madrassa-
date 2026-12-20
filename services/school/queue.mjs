import {createSchoolService,ServiceError} from './service.mjs';

/** Every recipient uses a durable idempotency key; expired claims never imply a resend. */
export async function processQueued({store,resolveUser,sms,lookupSms,limit=3}){
  const jobs=(await store.list('bulk_pending',null,null,null,'orderAsc')).slice(0,limit);
  await Promise.allSettled(jobs.map(async row=>{
    try{const owner=await resolveUser(row.owner);
    const service=createSchoolService({store,identity:async()=>owner,sms,lookupSms});
    await service({action:'bulk.next',schoolId:row.tenant,jobId:row.id},{});}
    catch(error){
      if(error instanceof ServiceError && [401,403,404].includes(error.status)){
        const current=await store.get(row.id);
        if(current&&current.kind==='bulk_pending')await store.swap(current.id,current.revision,{...current,kind:'bulk_paused',json:{...current.json,status:'PAUSED'}});
      }else throw error;
    }
  }));
}
