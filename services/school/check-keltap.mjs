import {keltap} from './keltap.mjs';

try {
  const result = await keltap(process.env).check();
  console.log(JSON.stringify(result));
  if (!result.approvedSender || result.smsBalance <= 0) process.exitCode = 1;
} catch (error) {
  console.error('Keltap setup check failed:', error.code ?? 'connection_failed');
  process.exitCode = 1;
}
