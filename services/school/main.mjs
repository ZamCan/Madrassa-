import { createSchoolService, ServiceError } from './service.mjs';
import { AppwriteTransport, twilio } from './appwrite.mjs';
import {brevo} from './brevo.mjs';
import {keltap} from './keltap.mjs';
import {processQueued} from './queue.mjs';
import {schoolStore} from './storage.mjs';
import {verifyScheduled} from './scheduled-proof.mjs';

export default async ({req,res,error})=>{
  try {
    const jwt=req.headers?.['x-appwrite-user-jwt'];
    const endpoint=process.env.APPWRITE_FUNCTION_API_ENDPOINT, project=process.env.APPWRITE_FUNCTION_PROJECT_ID;
    // Appwrite injects a per-execution server key with the function's configured scopes.
    const key=req.headers?.['x-appwrite-key'];
    if (!endpoint || !project || !key) throw new ServiceError(503,'server_configuration');
    const serverApi=new AppwriteTransport({endpoint,project,key});
    const store=schoolStore(process.env,serverApi);
    const smsProvider=process.env.MADRASSA_SMS_PROVIDER ?? 'twilio';
    const legacySms=twilio(process.env);
    const sms=smsProvider==='keltap'?keltap(process.env):smsProvider==='twilio'?legacySms:undefined;
    const lookupSms=provider=>provider==='twilio'?legacySms:undefined;
    if(!jwt && req.headers?.['x-appwrite-trigger']==='schedule'){
      await verifyScheduled(req,serverApi,{functionId:process.env.APPWRITE_FUNCTION_ID});
      await processQueued({store,sms,lookupSms,resolveUser:id=>serverApi.call('GET','/users/'+encodeURIComponent(id)),limit:3});
      return res.json({ok:true},200,{'Cache-Control':'no-store'});
    }
    if(!jwt)throw new ServiceError(401,'sign_in_required');
    const identityApi=new AppwriteTransport({endpoint,project,jwt});
    const service=createSchoolService({identity:()=>identityApi.call('GET','/account'),store,sms,lookupSms,
      email:brevo(process.env), resolveUser:id=>serverApi.call('GET','/users/'+encodeURIComponent(id))});
    const body=req.bodyJson??JSON.parse(req.bodyText??'{}');
    return res.json({ok:true,result:await service(body,{})},200,{'Cache-Control':'no-store'});
  } catch (failure) {
    const status=failure instanceof ServiceError?failure.status:500;
    // Never log JWTs, session cookies, contact details, snapshots, hashes or SMS text.
    error(JSON.stringify({event:'school_service_failure',status,code:failure instanceof ServiceError?failure.code:'internal_error'}));
    return res.json({ok:false,error:failure instanceof ServiceError?failure.code:'internal_error'},status,{'Cache-Control':'no-store'});
  }
};
