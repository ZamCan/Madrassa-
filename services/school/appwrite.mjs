import { ServiceError } from './service.mjs';
const query=(method,attribute,values)=>JSON.stringify({method,...(attribute?{attribute}:{}),...(values?{values}:{})});

export class AppwriteTransport {
  constructor({endpoint,project,key,jwt,fetcher=fetch}) {
    const url=new URL(endpoint);
    if (url.protocol!=='https:' || url.username || url.password || url.search || url.hash) throw new ServiceError(503,'server_configuration');
    this.endpoint=endpoint.replace(/\/$/,'');this.project=project;this.key=key;this.jwt=jwt;this.fetcher=fetcher;
  }
  async call(method,path,body,queries) {
    const url=new URL(this.endpoint+path);
    for (const value of queries??[]) url.searchParams.append('queries[]',value);
    const response=await this.fetcher(url,{method,redirect:'error',signal:AbortSignal.timeout(20000),
      headers:{'X-Appwrite-Project':this.project,'Content-Type':'application/json',...(this.key?{'X-Appwrite-Key':this.key}:{}),...(this.jwt?{'X-Appwrite-JWT':this.jwt}:{})},
      ...(body===undefined?{}:{body:JSON.stringify(body)})});
    const reader=response.body?.getReader();let size=0,parts=[];
    if (reader) try {
      for (;;) { const {done,value}=await reader.read();if (done) break;
        if ((size+=value.length)>2_000_000) throw new ServiceError(502,'provider_response_size');parts.push(value); }
    } finally { reader.releaseLock(); }
    const bytes=new Uint8Array(size);let offset=0;for (const part of parts) { bytes.set(part,offset);offset+=part.length; }
    let payload={};try { if (size) payload=JSON.parse(new TextDecoder().decode(bytes)); } catch { throw new ServiceError(502,'provider_response_invalid'); }
    if (!response.ok) throw new ServiceError([400,401,403,404,409,429].includes(response.status)?response.status:502,
      response.status===401?'sign_in_required':response.status===409?'row_conflict':'provider_request_failed');
    return payload;
  }
}
const decode=row=>row?{id:row.$id,kind:row.kind,tenant:row.tenant,owner:row.owner,revision:row.revision,expires:row.expires,json:JSON.parse(row.payload)}:null;
const encode=row=>({kind:row.kind,tenant:row.tenant,owner:row.owner,revision:row.revision,expires:row.expires,payload:JSON.stringify(row.json)});
export class AppwriteStore {
  constructor(api,database,table) {
    if (![database,table].every(id=>/^[A-Za-z0-9][A-Za-z0-9._-]{0,35}$/.test(id??''))) throw new ServiceError(503,'server_configuration');
    this.api=api;this.path='/tablesdb/'+encodeURIComponent(database)+'/tables/'+encodeURIComponent(table)+'/rows';
  }
  async get(id) {
    try { return decode(await this.api.call('GET',this.path+'/'+encodeURIComponent(id))); }
    catch (error) { if (error instanceof ServiceError && error.status===404) return null;throw error; }
  }
  async create(row) { return decode(await this.api.call('POST',this.path,{rowId:row.id,data:encode(row),permissions:[]})); }
  async swap(id,expected,row) {
    if (!Number.isSafeInteger(expected) || expected<0) throw new ServiceError(409,'revision_conflict');
    const next={...row,revision:expected+1};
    // The revision predicate is evaluated by the database update itself, not by a preceding read.
    const result=await this.api.call('PATCH',this.path,{data:encode(next),queries:[query('equal','$id',[id]),query('equal','revision',[expected])]});
    if (result.total!==1 || result.rows?.length!==1) throw new ServiceError(409,'revision_conflict');
    return decode(result.rows[0]);
  }
  async list(kind,tenant=null,owner=null,cursor=null,direction='orderDesc') {
    const filters=[query('equal','kind',[kind]),query('limit',null,[100]),query(direction,'$createdAt')];
    if (tenant!==null) filters.push(query('equal','tenant',[tenant]));
    if (owner!==null) filters.push(query('equal','owner',[owner]));
    if (cursor) filters.push(query('cursorAfter',null,[cursor]));
    return (await this.api.call('GET',this.path,undefined,filters)).rows.map(decode);
  }
}
export function twilio(environment,fetcher=fetch) {
  const configured=!!(environment.TWILIO_ACCOUNT_SID && environment.TWILIO_AUTH_TOKEN && environment.TWILIO_FROM);
  async function call(path,body) {
    const response=await fetcher('https://api.twilio.com/2010-04-01/Accounts/'+encodeURIComponent(environment.TWILIO_ACCOUNT_SID)+path,
      {method:body?'POST':'GET',redirect:'error',signal:AbortSignal.timeout(15000),headers:{
        Authorization:'Basic '+Buffer.from(environment.TWILIO_ACCOUNT_SID+':'+environment.TWILIO_AUTH_TOKEN).toString('base64'),
        ...(body?{'Content-Type':'application/x-www-form-urlencoded'}:{})},...(body?{body:new URLSearchParams(body)}:{})});
    if (!response.ok) throw new ServiceError(502,'sms_provider_failed');return response.json();
  }
  return {name:'twilio',configured,
    async send(phone,message) {
      if (!configured || !/^\+[1-9][0-9]{7,14}$/.test(phone??'')) throw new ServiceError(503,'sms_setup_required');
      const result=await call('/Messages.json',{From:environment.TWILIO_FROM,To:phone,Body:message});
      if (!/^SM[a-f0-9]{32}$/i.test(result.sid??'')) throw new ServiceError(502,'sms_response_invalid');return {id:result.sid};
    },
    async status(id) {
      if (!configured || !/^SM[a-f0-9]{32}$/i.test(id??'')) throw new ServiceError(400,'sms_message_id');
      const result=await call('/Messages/'+id+'.json');
      return result.status==='delivered'?'DELIVERED':['failed','undelivered','canceled'].includes(result.status)?'FAILED':
        ['accepted','scheduled','queued','sending','sent'].includes(result.status)?'ACCEPTED':'UNKNOWN';
    }};
}
