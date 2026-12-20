import {ServiceError} from './service.mjs';

/** A caller-supplied trigger header is not sufficient authorization. */
export async function verifyScheduled(req,api,{functionId,now=Date.now}){
  const executionId=req.headers?.['x-appwrite-execution-id'];
  if(req.headers?.['x-appwrite-trigger']!=='schedule'||!executionId||!functionId)throw new ServiceError(401,'schedule_verification_required');
  const execution=await api.call('GET','/functions/'+encodeURIComponent(functionId)+'/executions/'+encodeURIComponent(executionId));
  const age=now()-Date.parse(execution.$createdAt);
  if(execution.$id!==executionId||execution.trigger!=='schedule'||execution.status!=='processing'
      ||execution.resourceId&&execution.resourceId!==functionId||!Number.isFinite(age)||age<0||age>120000)throw new ServiceError(401,'schedule_verification_required');
}
