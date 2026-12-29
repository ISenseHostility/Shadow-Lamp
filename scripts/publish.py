#!/usr/bin/env python3
"""Uploads the jars in dist/ to CurseForge, one file per loader and Minecraft line.

    CURSEFORGE_TOKEN=... CURSEFORGE_PROJECT_ID=... python3 scripts/publish.py --type release --changelog "What's new"

Everything is checked before the first upload. With --dry-run nothing is uploaded, and the token is optional.
Only needs Python itself. targets.json says which jar runs on what.
"""
import argparse
import json
import os
import pathlib
import re
import sys
import urllib.error
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parent.parent
API = 'https://minecraft.curseforge.com/api'
LOADER_NAMES = {'fabric': 'Fabric', 'forge': 'Forge', 'neoforge': 'NeoForge'}


def call(path, token, body=None, content_type=None):
    headers = {'X-Api-Token': token, 'User-Agent': 'shadow-lamp-publisher', 'Accept': 'application/json'}
    if content_type:
        headers['Content-Type'] = content_type
    try:
        with urllib.request.urlopen(urllib.request.Request(API + path, data=body, headers=headers), timeout=120) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        raise SystemExit(f'CurseForge said {error.code} to {path}: {error.read().decode(errors="replace")[:500]}') from None


def version_ids(token):
    """CurseForge lists some versions several times, for mods, plugins and add-ons. Keep the ones for mods."""
    kinds = {kind['id']: kind['slug'] for kind in call('/game/version-types', token)}
    ids = {}
    for version in call('/game/versions', token):
        kind = kinds.get(version['gameVersionTypeID'], '')
        if kind in ('java', 'modloader', 'environment') or re.fullmatch(r'minecraft-\d+-\d+', kind):
            ids[version['name']] = version['id']
    return ids


def mod_version():
    return re.search(r'^mod_version=(.+)$', (ROOT / 'gradle.properties').read_text(), re.M).group(1).strip()


def plan(only):
    """What to upload, in order."""
    version, files, known = mod_version(), [], set()
    for target in json.loads((ROOT / 'targets.json').read_text()):
        name = f'{target["loader"]}-{target["line"]}'
        known.add(name)
        if only and name not in only:
            continue
        jar = ROOT / 'dist' / f'shadow-lamp-{name}-{version}.jar'
        if not jar.is_file():
            raise SystemExit(f'{jar.relative_to(ROOT)} is missing. Run ./gradlew build first.')
        files.append({
            'jar': jar,
            'title': f'Shadow Lamp {version} [{" & ".join(target["loaders"])} {target["line"]} LTS]',
            'versions': [*target['minecraft'], *target['loaders'], f'Java {target["java"]}', 'Client', 'Server'],
            'needs': ['fabric-api'] if target['loader'] == 'fabric' else [],
        })
    if unknown := set(only) - known:
        raise SystemExit(f'No such jar: {", ".join(sorted(unknown))}. Pick from: {", ".join(sorted(known))}')
    return files


def upload(project, token, item, ids, release_type, changelog):
    metadata = {
        'changelog': changelog,
        'changelogType': 'markdown',
        'displayName': item['title'],
        'gameVersions': [ids[name] for name in item['versions']],
        'releaseType': release_type,
    }
    if item['needs']:
        metadata['relations'] = {'projects': [{'slug': slug, 'type': 'requiredDependency'} for slug in item['needs']]}
    boundary = uuid.uuid4().hex
    body = b''.join((
        f'--{boundary}\r\nContent-Disposition: form-data; name="metadata"\r\nContent-Type: application/json\r\n\r\n'.encode(),
        json.dumps(metadata).encode(),
        f'\r\n--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{item["jar"].name}"\r\nContent-Type: application/java-archive\r\n\r\n'.encode(),
        item['jar'].read_bytes(),
        f'\r\n--{boundary}--\r\n'.encode(),
    ))
    return call(f'/projects/{project}/upload-file', token, body, f'multipart/form-data; boundary={boundary}')['id']


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--type', choices=('release', 'beta', 'alpha'), default='release')
    parser.add_argument('--changelog', default='')
    parser.add_argument('--only', default='', help='jars to upload, for example "fabric-1.20.1 forge-26.x" (default: all)')
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()
    token, project = os.environ.get('CURSEFORGE_TOKEN', ''), os.environ.get('CURSEFORGE_PROJECT_ID', '')
    # GitHub's form has a single-line box, so \n stands for a line break.
    changelog = args.changelog.strip().replace('\\n', '\n') or f'Shadow Lamp {mod_version()}'

    files = plan(args.only.replace(',', ' ').split())
    if not args.dry_run:
        if not token:
            raise SystemExit('The CURSEFORGE_TOKEN secret is not set. Add it under Settings > Secrets and variables > Actions.')
        if not project.isdigit():
            raise SystemExit('The CURSEFORGE_PROJECT_ID variable is not set to a number. It is on the right side of your CurseForge project page.')
    ids = version_ids(token) if token else None
    if ids is not None and (missing := {name for item in files for name in item['versions']} - ids.keys()):
        raise SystemExit(f'CurseForge does not know these versions yet: {", ".join(sorted(missing))}')

    left = [item['jar'].name.removeprefix('shadow-lamp-').removesuffix(f'-{mod_version()}.jar') for item in files]
    try:
        for item in files:
            print(f'{item["title"]}\n    {item["jar"].name}, {item["jar"].stat().st_size // 1024} KB, for {", ".join(item["versions"])}', flush=True)
            if not args.dry_run:
                print(f'    uploaded as file {upload(project, token, item, ids, args.type, changelog)}', flush=True)
            left.pop(0)
    finally:
        if left:
            print(f'\nNot uploaded. To go on from here, run again with only: {" ".join(left)}', flush=True)
    if args.dry_run:
        print(f'\nDry run: nothing was uploaded.{"" if token else " No token, so CurseForge was not asked about the versions."}')


if __name__ == '__main__':
    sys.exit(main())
