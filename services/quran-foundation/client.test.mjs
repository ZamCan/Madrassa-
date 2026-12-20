import test from 'node:test';
import assert from 'node:assert/strict';
import {createQuranClient, ATTRIBUTION} from './client.mjs';
const env = {QF_CLIENT_ID:'mock-id',QF_CLIENT_SECRET:'mock-secret'};
const reply = (status, body) => ({status,ok:status>=200&&status<300,json:async()=>body});
test('missing credentials and invalid environment fail closed',()=>{
  assert.throws(()=>createQuranClient({env:{}}),/credentials/);
  assert.throws(()=>createQuranClient({env:{...env,QF_ENV:'invalid'}}),/environment|QF_ENV/);
});
test('prelive default, scoped auth, headers, token reuse and source credit',async()=>{
  let tokens=0, calls=0;
  const client=createQuranClient({env,request:async(url,opts)=>{
    if(url.endsWith('/oauth2/token')){
      tokens++;
      assert.equal(url,'https://prelive-oauth2.quran.foundation/oauth2/token');
      assert.equal(opts.body.get('scope'),'content.quran.read');
      assert.equal(opts.body.get('grant_type'),'client_credentials');
      return reply(200,{access_token:'mock-token',expires_in:3600});
    }
    calls++;
    assert.equal(url,'https://apis-prelive.quran.foundation/content/api/v4/chapters');
    assert.equal(opts.headers['x-auth-token'],'mock-token');
    assert.equal(opts.headers['x-client-id'],'mock-id');
    return reply(200,{chapters:[{id:1}]});
  }});
  assert.equal((await client.chapters()).source,ATTRIBUTION);
  await client.chapters();
  assert.equal(tokens,1);assert.equal(calls,2);
});
test('401 renews token only once; persistent failure propagates',async()=>{
  let tokens=0,calls=0;
  const client=createQuranClient({env,request:async(url)=>{
    if(url.endsWith('/oauth2/token'))return reply(200,{access_token:'mock-'+(++tokens),expires_in:3600});
    calls++;return reply(401,{});
  }});
  await assert.rejects(client.chapters(),/HTTP 401/);
  assert.equal(tokens,2);assert.equal(calls,2);
});
test('403 does not loop, malformed payload is rejected',async()=>{
  for(const status of [403,200]){
    let calls=0;
    const client=createQuranClient({env,request:async(url)=>{
      if(url.endsWith('/oauth2/token'))return reply(200,{access_token:'mock',expires_in:3600});
      calls++;return reply(status,{});
    }});
    await assert.rejects(client.chapters(),status===403?/HTTP 403/:/Missing QF chapters/);
    assert.equal(calls,1);
  }
});
