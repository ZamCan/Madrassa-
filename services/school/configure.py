#!/usr/bin/env python3
"""Prepare local deployment configuration and a public connection link. No network calls."""
import argparse,json,re
from pathlib import Path
from urllib.parse import urlsplit,urlencode
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--project',required=True,help='Dedicated Madrassa project ID')
parser.add_argument('--endpoint',required=True,help='HTTPS regional Appwrite API endpoint ending /v1')
parser.add_argument('--output',default='appwrite.config.json')
args=parser.parse_args()
if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,35}',args.project):parser.error('Invalid project ID')
u=urlsplit(args.endpoint)
if u.scheme!='https' or not u.hostname or u.username or u.password or u.query or u.fragment or u.path.rstrip('/')!='/v1':parser.error('Use an HTTPS endpoint ending /v1 without credentials or query')
config=json.loads((Path(__file__).parent/'appwrite.config.json').read_text())
config['projectId']=args.project;config['endpoint']=args.endpoint.rstrip('/')
Path(args.output).write_text(json.dumps(config,indent=2)+'\n')
print('Prepared '+args.output+'; no resources were created.')
print('Paste in app → School services → Connection:')
print('madrassa://connect?'+urlencode({'endpoint':config['endpoint'],'project':args.project,'function':'school-service'}))
