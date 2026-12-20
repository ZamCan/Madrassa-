import {AppwriteStore} from './appwrite.mjs';
import {D1Store,D1HttpDatabase} from './d1.mjs';
import {ServiceError} from './service.mjs';

/** One authoritative store per deployment; never silently falls back or writes to both. */
export function schoolStore(environment,serverApi){
  const selected=environment.MADRASSA_STORE??'appwrite';
  if(selected==='d1')return new D1Store(new D1HttpDatabase({account:environment.CLOUDFLARE_ACCOUNT_ID,database:environment.MADRASSA_D1_DATABASE_ID,token:environment.MADRASSA_D1_API_TOKEN}));
  if(selected!=='appwrite')throw new ServiceError(503,'server_configuration');
  return new AppwriteStore(serverApi,environment.MADRASSA_DATABASE_ID,environment.MADRASSA_TABLE_ID);
}
