import test from 'node:test';
import assert from 'node:assert/strict';
import {SqliteFixture} from './sqlite-fixture.mjs';
import {D1HttpDatabase,D1Store} from '../d1.mjs';
import {schoolStore} from '../storage.mjs';
import {AppwriteStore} from '../appwrite.mjs';
const row=(id,tenant='school-1')=>({id,kind:'message',tenant,owner:'parent-1',revision:0,expires:0,json:{text:'Fixture'}});
const rejected=(run,code)=>assert.rejects(run,e=>e.code===code);

test('D1 atomic revision predicate allows only one concurrent writer',async()=>{
 const store=new SqliteFixture();const created=await store.create(row('r-1'));assert.equal(created.revision,0);
 const outcomes=await Promise.allSettled([store.swap('r-1',0,{...created,json:{text:'A'}}),store.swap('r-1',0,{...created,json:{text:'B'}})]);
 assert.equal(outcomes.filter(o=>o.status==='fulfilled').length,1);assert.equal((await store.get('r-1')).revision,1);
 await rejected(()=>store.create(row('r-1')),'row_conflict');await rejected(()=>store.swap('r-1',1,row('different')),'revision_conflict');
});
test('D1 binds SQL injection inputs and scopes list cursors to tenant and owner',async()=>{
 const store=new SqliteFixture();store.now=()=>10;
 await store.create(row('a'));await store.create(row('b'));await store.create(row('c','foreign-school'));
 assert.deepEqual((await store.list('message','school-1',null,null,'orderAsc')).map(r=>r.id),['a','b']);
 assert.deepEqual((await store.list('message','school-1',null,'a','orderAsc')).map(r=>r.id),['b']);
 assert.deepEqual(await store.list('message','school-1',null,'c','orderAsc'),[]);
 assert.deepEqual(await store.list("' OR 1=1 --"),[]);assert.equal(await store.get("' OR 1=1 --"),null);
 await rejected(()=>store.list('message',null,null,null,'DROP TABLE'),'invalid_sort');
 assert.equal((await store.get('a')).tenant,'school-1');
});
test('D1 HTTP transport uses server-only token, bounded HTTPS request and maps conflicts',async()=>{
 let options,calls=0;
 const config={account:'a'.repeat(32),database:'11111111-2222-3333-4444-555555555555',token:'fixture-server-secret'};
 const api=new D1HttpDatabase({...config,fetcher:async(url,request)=>{calls++;options=request;assert.ok(String(url).startsWith('https://api.cloudflare.com/'));return new Response(JSON.stringify({success:true,result:[{success:true,results:[{id:'1'}]}]}));}});
 assert.deepEqual((await api.prepare('SELECT ?').bind("untrusted'input").all()).results,[{id:'1'}]);assert.equal(calls,1);assert.equal(options.redirect,'error');assert.equal(options.headers.Authorization,'Bearer fixture-server-secret');assert.deepEqual(JSON.parse(options.body),{sql:'SELECT ?',params:["untrusted'input"]});
 const failed=new D1HttpDatabase({...config,fetcher:async()=>new Response(JSON.stringify({success:false,errors:[{message:'UNIQUE constraint failed: school_service_rows.id'}]}),{status:400})});
 await rejected(()=>new D1Store(failed).create(row('a')),'row_conflict');
 const oversized=new D1HttpDatabase({...config,fetcher:async()=>new Response('x'.repeat(2_000_001))});
 await rejected(()=>oversized.query('SELECT 1',[]),'database_response_size');
});
test('database selection fails closed and never silently falls back',()=>{
 assert.ok(schoolStore({MADRASSA_DATABASE_ID:'madrassa',MADRASSA_TABLE_ID:'school-service'}, {}) instanceof AppwriteStore);
 assert.throws(()=>schoolStore({MADRASSA_STORE:'d1'},{}),e=>e.code==='server_configuration');
 assert.throws(()=>schoolStore({MADRASSA_STORE:'typo'},{}),e=>e.code==='server_configuration');
});
