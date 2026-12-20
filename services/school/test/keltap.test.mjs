import assert from 'node:assert/strict';
import test from 'node:test';
import {keltap} from '../keltap.mjs';

const config = {KELTAP_API_KEY:'fixture-key', KELTAP_SENDER_NAME:'EDUNOOR'};
const response = (data, status=200)=>Response.json({success:true,data},{status});
const messageId = 'message_' + 'a'.repeat(24);

test('Keltap accepts the documented null-data send response with a stable deduplication key', async()=>{
  const sms = keltap(config, async(url, request)=>{
    assert.equal(url, 'https://portal.keltap.co.tz/api/v1/messages');
    assert.equal(request.headers.Authorization, 'Bearer fixture-key');
    assert.equal(request.headers['Idempotency-Key'], 'madrassa-' + messageId);
    assert.equal(request.redirect, 'error');
    assert.deepEqual(JSON.parse(request.body), {
      sender_name:'EDUNOOR', messages:[{receiver:'255712345678',content:'Notice'}],
    });
    return response(null,201);
  });
  assert.deepEqual(await sms.send('+255712345678','Notice',messageId),{id:null});
  await assert.rejects(sms.send('+254712345678','Notice',messageId), {code:'sms_recipient_invalid'});
});

test('Keltap setup checks use read-only balance and sender-list calls', async()=>{
  const sms = keltap(config, async(url, request)=>{
    assert.equal(request.method,'GET');
    return url.endsWith('/balance')
      ? response({sms_balance:12})
      : response({data:[{name:'EDUNOOR',status:'approved',is_disabled:false}]});
  });
  assert.deepEqual(await sms.check(),{approvedSender:true,smsBalance:12});
  await assert.rejects(keltap({}).check(),{code:'sms_setup_required'});
});

test('Keltap distinguishes provider rejections from ambiguous failures', async()=>{
  for (const [http, code] of [[400,'sms_provider_rejected'],[503,'sms_provider_failed']]){
    let calls = 0;
    const sms = keltap(config,async()=>{calls++;return new Response('',{status:http});});
    await assert.rejects(sms.send('+255712345678','Notice',messageId),{code});
    assert.equal(calls,1);
  }
});
