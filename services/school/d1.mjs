import {ServiceError} from './service.mjs';

const decode=row=>row?{id:row.id,kind:row.kind,tenant:row.tenant,owner:row.owner,
  json:JSON.parse(row.payload),revision:row.revision,expires:row.expires}:null;
const values=row=>[row.kind,row.tenant,row.owner,JSON.stringify(row.json),row.revision,row.expires];

/** Compatible with D1 Workers bindings and the server-only HTTP transport below. */
export class D1Store {
  constructor(database,{now=Date.now}={}){this.database=database.withSession?database.withSession('first-primary'):database;this.now=now;}
  async execute(sql,parameters=[]){
    let result;
    try{result=await this.database.prepare(sql).bind(...parameters).all();}
    catch(error){
      // Never echo SQL, private payloads or provider error bodies to clients/logs.
      if(/UNIQUE constraint failed|PRIMARY KEY constraint failed/i.test(error?.message??''))throw new ServiceError(409,'row_conflict');
      if(error instanceof ServiceError)throw error;
      throw new ServiceError(502,'database_unavailable');
    }
    if(!result?.success||!Array.isArray(result.results))throw new ServiceError(502,'database_unavailable');
    return result.results;
  }
  async get(id){return decode((await this.execute('SELECT * FROM school_service_rows WHERE id = ? LIMIT 1',[id]))[0]);}
  async create(row){
    const result=await this.execute('INSERT INTO school_service_rows (id,kind,tenant,owner,payload,revision,expires,created_at) VALUES (?,?,?,?,?,?,?,?) RETURNING *',
      [row.id,...values(row),this.now()]);
    if(result.length!==1)throw new ServiceError(502,'database_unavailable');return decode(result[0]);
  }
  async swap(id,expected,row){
    if(!Number.isSafeInteger(expected)||expected<0||row.id!==id)throw new ServiceError(409,'revision_conflict');
    const result=await this.execute('UPDATE school_service_rows SET kind=?,tenant=?,owner=?,payload=?,revision=?,expires=? WHERE id=? AND revision=? RETURNING *',
      [...values({...row,revision:expected+1}),id,expected]);
    if(result.length!==1)throw new ServiceError(409,'revision_conflict');return decode(result[0]);
  }
  async list(kind,tenant=null,owner=null,cursor=null,direction='orderDesc'){
    if(!['orderAsc','orderDesc'].includes(direction))throw new ServiceError(400,'invalid_sort');
    const filters=['kind=?'],parameters=[kind],ascending=direction==='orderAsc';
    if(tenant!==null){filters.push('tenant=?');parameters.push(tenant);}
    if(owner!==null){filters.push('owner=?');parameters.push(owner);}
    if(cursor){
      const anchor=(await this.execute('SELECT created_at,id FROM school_service_rows WHERE id=? AND '+filters.join(' AND '),[cursor,...parameters]))[0];
      if(!anchor)return [];
      const sign=ascending?'>':'<';filters.push('(created_at '+sign+' ? OR (created_at=? AND id '+sign+' ?))');parameters.push(anchor.created_at,anchor.created_at,anchor.id);
    }
    const order=ascending?'ASC':'DESC';
    return (await this.execute('SELECT * FROM school_service_rows WHERE '+filters.join(' AND ')+' ORDER BY created_at '+order+', id '+order+' LIMIT 100',parameters)).map(decode);
  }
}

/** Keep the narrowly scoped Cloudflare token in backend variables, never in the APK. No automatic write retries. */
export class D1HttpDatabase {
  constructor({account,database,token,fetcher=fetch}){
    if(!/^[a-f0-9]{32}$/i.test(account??'')||!/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i.test(database??'')||typeof token!=='string'||!token.trim())throw new ServiceError(503,'server_configuration');
    this.url='https://api.cloudflare.com/client/v4/accounts/'+account+'/d1/database/'+database+'/query';this.token=token;this.fetcher=fetcher;
  }
  prepare(sql){return {bind:(...params)=>({all:()=>this.query(sql,params)})};}
  async query(sql,params){
    const response=await this.fetcher(this.url,{method:'POST',redirect:'error',signal:AbortSignal.timeout(20000),headers:{Authorization:'Bearer '+this.token,'Content-Type':'application/json'},body:JSON.stringify({sql,params:params.map(String)})});
    const reader=response.body?.getReader();let size=0;const parts=[];
    if(reader)try{for(;;){const next=await reader.read();if(next.done)break;size+=next.value.length;if(size>2_000_000)throw new ServiceError(502,'database_response_size');parts.push(next.value);}}finally{reader.releaseLock();}
    let packet;try{packet=JSON.parse(Buffer.concat(parts).toString('utf8'));}catch{throw new ServiceError(502,'database_unavailable');}
    if(!response.ok||packet.success!==true||packet.result?.length!==1||packet.result[0]?.success!==true){
      const message=(packet.errors??[]).map(e=>e.message??'').join(' ')+(packet.result??[]).map(r=>r.error??'').join(' ');
      if(/UNIQUE constraint failed|PRIMARY KEY constraint failed/i.test(message))throw new ServiceError(409,'row_conflict');
      throw new ServiceError(response.status===429?429:502,'database_unavailable');
    }
    return packet.result[0];
  }
}
