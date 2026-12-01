#!/usr/bin/env python3
"""Recover the local pilot's temporary HTTPS address and Telegram controls."""

import argparse
import fcntl
import json
import ipaddress
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request


ROOT = Path(__file__).resolve().parent.parent
LOCAL = ROOT / '.local'
PILOT = ROOT / 'compose.pilot.yml'
STATE = LOCAL / 'pilot-https-state.json'
DOCKER = shutil.which('docker') or '/usr/local/bin/docker'
CONTAINER = 'yolchi-local-https'
APP_CONTAINER = 'yolchi-bot-app-1'
CONTROLS_VERSION = 4
_next_docker_start = 0
_next_app_restart = 0


def docker(*arguments):
    return subprocess.run(
        [DOCKER, *arguments], cwd=ROOT, capture_output=True, text=True,
        check=True, timeout=90).stdout


def compose(*arguments):
    return docker('compose', '--env-file', str(ROOT / '.env.bot'),
                  '-f', str(ROOT / 'compose.yml'), '-f', str(PILOT), *arguments)


def frontend_available(url):
    try:
        with urllib.request.urlopen(url, timeout=6) as response:
            return response.status == 200 and b'<html' in response.read(8192).lower()
    except urllib.error.URLError as error:
        # A fresh tunnel can resolve in DNS while macOS still caches an earlier failed lookup.
        host = urllib.parse.urlsplit(url).hostname or ''
        if not isinstance(error.reason, socket.gaierror) or not host.endswith('.trycloudflare.com'):
            return False
        try:
            lookup = subprocess.run(
                ['/usr/bin/dig', '@1.1.1.1', '+short', '+time=2', '+tries=1', host, 'A'],
                capture_output=True, text=True, check=True, timeout=5)
            address = re.search(r'(?m)^(?:[0-9]{1,3}\.){3}[0-9]{1,3}$', lookup.stdout)
            if address is None:
                return False
            subprocess.run(['/usr/bin/dscacheutil', '-flushcache'],
                           capture_output=True, check=True, timeout=5)
            # Keep the original HTTPS hostname for SNI and certificate verification.
            response = subprocess.run(
                ['/usr/bin/curl', '--silent', '--show-error', '--fail', '--max-time', '6',
                 '--resolve', host + ':443:' + address.group(), url],
                capture_output=True, check=True, timeout=8)
            return b'<html' in response.stdout[:8192].lower()
        except (OSError, subprocess.SubprocessError):
            return False
    except OSError:
        return False


def dns_ready(url):
    result = subprocess.run(
        ['/usr/bin/dig', '@1.1.1.1', '+short', '+time=2', '+tries=1', urllib.parse.urlsplit(url).hostname, 'A'],
        capture_output=True, text=True, check=True, timeout=5)
    if not re.search(r'(?m)^(?:[0-9]{1,3}\.){3}[0-9]{1,3}$', result.stdout):
        return False
    # A failed early lookup can leave the new hostname in macOS's negative DNS cache.
    subprocess.run(['/usr/bin/dscacheutil', '-flushcache'],
                   capture_output=True, check=True, timeout=5)
    return True


def telegram(environment, method, body, allow_missing_message=False):
    endpoint = 'https://api.telegram.org/bot' + environment['TELEGRAM_BOT_TOKEN'] + '/' + method
    request = urllib.request.Request(endpoint, data=json.dumps(body).encode(),
                                     headers={'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            result = json.load(response)
    except urllib.error.HTTPError as error:
        if allow_missing_message and error.code == 400:
            return None
        raise RuntimeError('Telegram ' + method + ' HTTP ' + str(error.code)) from None
    if not result.get('ok'):
        raise RuntimeError('Telegram ' + method + ' rejected')
    return result['result']


def recovery_keyboard(url, owner, restored=False):
    rows = [[{'text': 'Tiklandi — ochish' if restored else 'Boshqaruvni ochish', 'web_app': {'url': url}}]]
    if owner:
        rows.append([{'text': '♻️ Mini App’ni tiklash', 'callback_data': 'mini_app_recover'}])
    return {'inline_keyboard': rows}


def sync_controls(environment, url):
    owner = int(environment['YOLCHI_OWNER_ID'])
    sql = ("select d.chat_id,d.telegram_message_id from deliveries d where d.kind='MENU'"
           " and d.state='SENT' and d.telegram_message_id is not null"
           " and (d.chat_id=%d or exists(select 1 from team t where t.user_id=d.chat_id and t.active))"
           " union all select t.user_id,0 from team t where t.active;") % owner
    output = docker('exec', 'yolchi-bot-postgres-1', 'psql', '-X', '-At', '-v',
                    'ON_ERROR_STOP=1', '-U', 'yolchi', '-d', 'yolchi_pilot', '-c', sql)
    messages = [tuple(map(int, line.split('|'))) for line in output.splitlines() if line.strip()]
    chats = {owner, *(chat for chat, message in messages)}
    button = {'type': 'web_app', 'text': 'Boshqaruv', 'web_app': {'url': url}}
    telegram(environment, 'setChatMenuButton', {'menu_button': button})
    inaccessible = set()
    for chat in sorted(chats):
        try:
            telegram(environment, 'setChatMenuButton', {'chat_id': chat, 'menu_button': button})
        except RuntimeError as error:
            if chat == owner or str(error) != 'Telegram setChatMenuButton HTTP 400':
                raise
            inaccessible.add(chat)
    if inaccessible:
        print('PILOT_HTTPS active accounts unavailable: ' + str(len(inaccessible)), flush=True)
    for params in [{}, *({'chat_id': chat} for chat in sorted(chats - inaccessible))]:
        current = telegram(environment, 'getChatMenuButton', params)
        if current.get('web_app', {}).get('url', '').rstrip('/') != url.rstrip('/'):
            raise RuntimeError('Telegram menu address was not updated')
    for chat, message in messages:
        if not message or chat in inaccessible:
            continue
        markup = recovery_keyboard(url, chat == owner)
        telegram(environment, 'editMessageReplyMarkup', {
            'chat_id': chat, 'message_id': message, 'reply_markup': markup,
        }, allow_missing_message=True)


def current_tunnel_url():
    process = subprocess.run(
        [DOCKER, 'logs', '--tail', '150', CONTAINER],
        capture_output=True, text=True, check=True, timeout=15)
    logs = process.stdout + process.stderr
    urls = re.findall(r'https://[a-z0-9-]+\.trycloudflare\.com', logs)
    return urls[-1] if urls else None


def sync_proxy_settings():
    # Trust only the current tunnel container, never an arbitrary forwarded header.
    networks = json.loads(docker('inspect', '--format', '{{json .NetworkSettings.Networks}}', CONTAINER))
    addresses = sorted({str(ipaddress.ip_address(network['IPAddress']))
                        for network in networks.values() if network.get('IPAddress')})
    if not addresses:
        raise RuntimeError('Tunnel proxy IP is unavailable')
    proxies = ','.join(addresses)
    content = PILOT.read_text()
    updated = content
    for key, value in [('YOLCHI_TRUSTED_PROXY_IPS', proxies),
                       ('YOLCHI_PROXY_CLIENT_IP_HEADER', 'CF-Connecting-IP')]:
        line = '      ' + key + ': "' + value + '"'
        pattern = r'(?m)^      ' + key + r':[^\n]*$'
        if re.search(pattern, updated):
            updated = re.sub(pattern, lambda match: line, updated)
        else:
            updated = updated.rstrip() + '\n' + line + '\n'
    if updated != content:
        temporary = PILOT.with_suffix('.yml.tmp')
        temporary.write_text(updated)
        temporary.chmod(PILOT.stat().st_mode & 0o777)
        os.replace(temporary, PILOT)
    return proxies


def recover(force=False):
    if not frontend_available('http://127.0.0.1:8088/'):
        raise RuntimeError('Local Mini App server is unavailable')
    content = PILOT.read_text()
    setting = re.search(r'(?m)^(\s+YOLCHI_MINI_APP_URL:)\s+(https://\S+)', content)
    if setting is None:
        raise RuntimeError('Pilot Mini App URL setting is missing')
    url = setting.group(2)
    available = frontend_available(url)
    if not available:
        time.sleep(2)
        available = frontend_available(url)
    if not available:
        candidate = current_tunnel_url()
        if candidate and candidate != url and dns_ready(candidate) and frontend_available(candidate):
            url = candidate
        else:
            print('PILOT_HTTPS restarting unavailable tunnel', flush=True)
            docker('restart', CONTAINER)
            for attempt in range(60):
                candidate = current_tunnel_url()
                if candidate and candidate != url and dns_ready(candidate) and frontend_available(candidate):
                    url = candidate
                    break
                time.sleep(2)
            else:
                raise RuntimeError('New HTTPS tunnel did not become available')
        if PILOT.read_text() != content:
            raise RuntimeError('Pilot settings changed during recovery')
        updated = content[:setting.start(2)] + url + content[setting.end(2):]
        temporary = PILOT.with_suffix('.yml.tmp')
        temporary.write_text(updated)
        temporary.chmod(PILOT.stat().st_mode & 0o777)
        os.replace(temporary, PILOT)

    proxy_ips = sync_proxy_settings()
    try:
        saved = json.loads(STATE.read_text())
        synchronized = (saved.get('url') == url and saved.get('proxy_ips') == proxy_ips
                        and saved.get('controls_version') == CONTROLS_VERSION
                        and time.time() - saved.get('checked_at', 0) < 300)
    except (OSError, ValueError):
        synchronized = False
    if synchronized and not force:
        return url
    if force and not dns_ready(url):
        raise RuntimeError('Mini App DNS is not ready yet')
    environment = json.loads(compose('config', '--format', 'json'))['services']['app']['environment']
    runtime = docker('inspect', '--format', '{{json .Config.Env}}', 'yolchi-bot-app-1')
    required = {'YOLCHI_MINI_APP_URL=' + url}
    required.update(key + '=' + str(environment[key]) for key in
                    ('YOLCHI_TRUSTED_PROXY_IPS', 'YOLCHI_PROXY_CLIENT_IP_HEADER') if key in environment)
    if not required.issubset(set(json.loads(runtime))):
        compose('up', '-d', '--no-deps', '--no-build', 'app')
    for attempt in range(30):
        if frontend_available(url):
            break
        time.sleep(2)
    else:
        raise RuntimeError('Mini App did not become ready after restarting')
    sync_controls(environment, url)
    temporary = STATE.with_suffix('.tmp')
    temporary.write_text(json.dumps({'url': url, 'proxy_ips': proxy_ips, 'controls_version': CONTROLS_VERSION, 'checked_at': time.time()}) + '\n')
    os.replace(temporary, STATE)
    print('PILOT_HTTPS synchronized ' + url, flush=True)
    return url


def network_available():
    # Offline periods must not rotate healthy tunnels or lose a pending owner request.
    try:
        with urllib.request.urlopen('https://www.cloudflare.com/cdn-cgi/trace', timeout=5) as response:
            return response.status == 200
    except OSError:
        return False


def ensure_docker():
    global _next_docker_start
    try:
        subprocess.run([DOCKER, 'info', '--format', '{{.ServerVersion}}'],
                       capture_output=True, check=True, timeout=8)
        return True
    except (OSError, subprocess.SubprocessError):
        if time.monotonic() >= _next_docker_start:
            _next_docker_start = time.monotonic() + 120
            subprocess.run(['/usr/bin/open', '-gj', '-a', 'Docker'],
                           capture_output=True, check=True, timeout=10)
        return False


def ensure_local_app():
    global _next_app_restart
    local = 'http://127.0.0.1:8088/'
    if frontend_available(local):
        return True
    time.sleep(2)
    if frontend_available(local):
        return True
    if time.monotonic() < _next_app_restart:
        return False
    _next_app_restart = time.monotonic() + 120
    compose('up', '-d', '--no-build', 'postgres', 'app')
    docker('restart', APP_CONTAINER)
    for attempt in range(25):
        if frontend_available(local):
            return True
        time.sleep(1)
    return False


def database(sql):
    return docker('exec', 'yolchi-bot-postgres-1', 'psql', '-X', '-At', '-v',
                  'ON_ERROR_STOP=1', '-U', 'yolchi', '-d', 'yolchi_pilot', '-c', sql)


def sql_text(value):
    return "'" + str(value).replace("'", "''") + "'"


def pending_recovery(environment):
    owner = int(environment['YOLCHI_OWNER_ID'])
    rows = json.loads(database(
        "select coalesce(json_agg(j),'[]') from (select j.id,j.actor,j.status_message_id,"
        "d.telegram_message_id as delivery_message_id from mini_app_recovery_jobs j"
        " left join deliveries d on d.id=j.status_delivery_id where j.actor=%d"
        " and j.state in ('PENDING','RUNNING') order by j.id limit 1) j;" % owner))
    return rows[0] if rows else None


def finish_recovery(job, environment, url):
    message = job.get('status_message_id') or job.get('delivery_message_id')
    if not message:
        # /recover status is sent through the normal durable publisher; wait for its message id.
        return False
    telegram(environment, 'editMessageText', {
        'chat_id': int(job['actor']), 'message_id': int(message),
        'text': '✅ Mini App tiklandi. Ochiq oynani to‘liq yoping va quyidagi tugmadan qayta oching.',
        'reply_markup': recovery_keyboard(url, True, restored=True),
    }, allow_missing_message=True)
    database("update mini_app_recovery_jobs set state='DONE',completed_at=now(),last_error=null,"
             "result_url=%s where id=%d and state in ('PENDING','RUNNING');"
             % (sql_text(url), int(job['id'])))
    return True


def cycle():
    if not ensure_docker() or not network_available():
        return
    if not ensure_local_app():
        return
    environment = json.loads(compose('config', '--format', 'json'))['services']['app']['environment']
    job = pending_recovery(environment)
    if job:
        database("update mini_app_recovery_jobs set state='RUNNING',attempted_at=now(),"
                 "attempts=attempts+1 where id=%d;" % int(job['id']))
    try:
        url = recover(force=job is not None)
        if job:
            finish_recovery(job, environment, url)
    except Exception as error:
        if job:
            reason = str(error) if type(error) is RuntimeError else type(error).__name__
            database("update mini_app_recovery_jobs set last_error=%s where id=%d;"
                     % (sql_text(reason[:200]), int(job['id'])))
        raise


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--watch', action='store_true', help='Check and recover every 10 seconds')
    watch = parser.parse_args().watch
    LOCAL.mkdir(exist_ok=True)
    with (LOCAL / 'pilot-https.lock').open('w') as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            print('PILOT_HTTPS recovery service is already running', flush=True)
            return
        while True:
            try:
                cycle()
            except Exception as error:
                # Never print exception URLs or command output, which may contain credentials.
                reason = str(error) if type(error) is RuntimeError else type(error).__name__
                print('PILOT_HTTPS recovery failed: ' + reason, flush=True)
                if not watch:
                    raise SystemExit(1) from None
            if not watch:
                return
            time.sleep(10)


if __name__ == '__main__':
    main()
