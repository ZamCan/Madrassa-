#!/usr/bin/env python3
"""Execute native schema literals and production tenant queries against real SQLite."""
from pathlib import Path
import argparse,json,re,shutil,sqlite3,subprocess,tempfile
project=Path(__file__).resolve().parents[2]
source=(project/'app/src/main/java/com/zamcan/madrassa/data/local/EduNoorDatabase.java').read_text()
archive=(project/'app/src/main/java/com/zamcan/madrassa/backup/SchoolArchive.java').read_text()
parser=argparse.ArgumentParser();parser.add_argument('--ecj');parser.add_argument('--write-schema',action='store_true');args=parser.parse_args()
def body(name):
    match=re.search(r'\bvoid\s+'+name+r'\s*\([^)]*\)\s*\{',source)
    assert match,name
    start=match.end();depth=1;i=start;quoted=False;escape=False
    while depth:
        c=source[i];i+=1
        if quoted:
            if escape:escape=False
            elif c=='\\':escape=True
            elif c=='"':quoted=False
        elif c=='"':quoted=True
        elif c=='{':depth+=1
        elif c=='}':depth-=1
    return source[start:i-1]
def statements(name):
    result=[]
    for match in re.finditer(r'db\.execSQL\((.*?)\);',body(name),re.S):
        expression=match.group(1);literals=re.findall(r'"(?:[^"\\]|\\.)*"',expression)
        remainder=re.sub(r'"(?:[^"\\]|\\.)*"','',expression)
        assert re.fullmatch(r'[\s+]*',remainder),expression
        result.append(''.join(json.loads(s) for s in literals))
    return result
for called in ['createAcademicSchema(db)','createContentShareSchema(db)','createStudentGroupSchema(db)']:assert called in body('onCreate')
sql=statements('onCreate')+statements('createAcademicSchema')+statements('createContentShareSchema')+statements('createStudentGroupSchema')
db=sqlite3.connect(':memory:')
for statement in sql:db.execute(statement)
with tempfile.TemporaryDirectory() as tmp:
    command=['javac','-encoding','UTF-8','-sourcepath',str(project/'app/src/main/java'),'-d',tmp,str(project/'manual/checks/DumpArchiveScopes.java')]
    if args.ecj:command=['java','-jar',str(Path(args.ecj).resolve()),'-8','-warn:none','-proc:none']+command[1:]
    subprocess.run(command,check=True)
    scopes=dict(line.split('\t',1) for line in subprocess.check_output(['java','-cp',tmp,'DumpArchiveScopes'],text=True).splitlines())
actual={r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")}
assert actual==scopes.keys(),(actual-scopes.keys(),scopes.keys()-actual)
schema={}
for table in scopes:
    columns=list(db.execute('PRAGMA table_info('+table+')'))
    schema[table]={r[1]:{'type':r[2],'required':bool(r[3] or r[5])} for r in columns}
if args.write_schema:
    out=project/'backend';out.mkdir(exist_ok=True)
    (out/'native-schema.json').write_text(json.dumps({'version':10,'tables':schema},indent=2)+'\n')
refs={'parent_id':'parents','student_id':'students','programme_id':'programmes','teacher_id':'ustadhs',
      'head_ustadh_id':'ustadhs','class_id':'class_groups','course_id':'courses','unit_id':'academic_units',
      'lesson_id':'lessons','assignment_id':'assignments','learner_id':'students','group_id':'student_groups','account_id':'ustadhs'}
for tenant in ['A','B']:
    for table,columns in schema.items():
        row={}
        for name,info in columns.items():
            if name=='madrassa_id':value='school-'+tenant
            elif name=='id':value=('school' if table=='madrassas' else table)+'-'+tenant
            elif name in refs:value=refs[name]+'-'+tenant
            elif name=='phone':value='+25570000000'+('1' if tenant=='A' else '2')
            elif info['type']=='TEXT':value=tenant
            elif info['type']=='REAL':value=1.5
            else:value=1
            row[name]=value
        db.execute('INSERT INTO '+table+' ('+','.join(row)+') VALUES ('+','.join('?' for _ in row)+')',list(row.values()))
db.commit();passed=0
for table,scope in scopes.items():
    rows=list(db.execute('SELECT * FROM '+table+' WHERE '+scope,('school-A',)))
    assert len(rows)==1,(table,rows);passed+=1
# Nested legacy academic rows with null tenant fields still belong only to their programme's school.
for table in ['courses','academic_units','lessons']:
    db.execute('UPDATE '+table+' SET madrassa_id=NULL WHERE id=?',(table+'-A',))
    assert len(list(db.execute('SELECT * FROM '+table+' WHERE '+scopes[table],('school-A',))))==1;passed+=1
db.commit()
delete_match=re.search(r'String\[\] deletion=\{(.*?)\};',archive,re.S);assert delete_match
order=re.findall(r'"([a-z_]+)"',delete_match[1]);assert set(order)==set(scopes) and len(order)==len(scopes)
# A late uniqueness conflict must restore every prior delete via rollback.
before={t:list(db.execute('SELECT * FROM '+t)) for t in scopes}
db.execute('BEGIN')
for table in order:db.execute('DELETE FROM '+table+' WHERE '+scopes[table],('school-A',))
try:
    db.execute('INSERT INTO ustadhs SELECT * FROM ustadhs')
    raise AssertionError('Collision accepted')
except sqlite3.IntegrityError:db.rollback()
assert before=={t:list(db.execute('SELECT * FROM '+t)) for t in scopes};passed+=1
# Exact production deletion order removes A without touching B.
db.execute('BEGIN')
for table in order:db.execute('DELETE FROM '+table+' WHERE '+scopes[table],('school-A',))
db.commit()
for table,scope in scopes.items():
    assert not list(db.execute('SELECT * FROM '+table+' WHERE '+scope,('school-A',))),table
    assert len(list(db.execute('SELECT * FROM '+table+' WHERE '+scope,('school-B',))))==1,table
    passed+=1
# The repair statements are idempotent and preserve committed data.
for _ in range(2):
    for statement in statements('createContentShareSchema')+statements('createStudentGroupSchema'):db.execute(statement)
assert len(list(db.execute('SELECT * FROM students')))==1;passed+=1
print(f'{passed} SQLite schema/isolation/rollback checks passed; {len(actual)} fresh-install tables.')
