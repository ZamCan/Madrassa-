import {DatabaseSync} from 'node:sqlite';
import {readFileSync} from 'node:fs';
import {D1Store} from '../d1.mjs';

/** Real SQLite executes the production SQL; this does not emulate Cloudflare networking. */
export class SqliteFixture extends D1Store {
  constructor(){
    const sql=new DatabaseSync(':memory:');sql.exec(readFileSync(new URL('../d1-schema.sql',import.meta.url),'utf8'));
    const binding={prepare:statement=>({bind:(...params)=>({all:async()=>({success:true,results:sql.prepare(statement).all(...params)})})})};
    super(binding);this.sql=sql;
  }
  get rows(){return new Map(this.sql.prepare('SELECT * FROM school_service_rows').all().map(row=>[row.id,{id:row.id,kind:row.kind,tenant:row.tenant,owner:row.owner,revision:row.revision,expires:row.expires,json:JSON.parse(row.payload)}]));}
}
