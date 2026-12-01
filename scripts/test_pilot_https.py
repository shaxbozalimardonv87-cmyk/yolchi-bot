import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import time
import unittest
from unittest.mock import patch


spec = importlib.util.spec_from_file_location('pilot_https', Path(__file__).with_name('pilot-https.py'))
pilot = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pilot)


class FrontendProbeTest(unittest.TestCase):
    def test_cached_dns_failure_probes_resolved_address_with_https_hostname(self):
        failure = pilot.urllib.error.URLError(pilot.socket.gaierror(-2, 'DNS cache'))
        with patch.object(pilot.urllib.request, 'urlopen', side_effect=failure), patch.object(
            pilot.subprocess, 'run', side_effect=[
                subprocess.CompletedProcess([], 0, stdout='104.16.230.132\n', stderr=''),
                subprocess.CompletedProcess([], 0, stdout='', stderr=''),
                subprocess.CompletedProcess([], 0, stdout=b'<html>Mini App</html>', stderr=b''),
            ]) as commands:
            self.assertTrue(pilot.frontend_available('https://new.trycloudflare.com'))
            self.assertEqual(commands.call_args_list[2].args[0], [
                '/usr/bin/curl', '--silent', '--show-error', '--fail', '--max-time', '6',
                '--resolve', 'new.trycloudflare.com:443:104.16.230.132',
                'https://new.trycloudflare.com',
            ])

    def test_http_tunnel_error_is_unavailable(self):
        failure = pilot.urllib.error.HTTPError('https://old.trycloudflare.com', 530, 'Tunnel lost', {}, None)
        with patch.object(pilot.urllib.request, 'urlopen', side_effect=failure), patch.object(
            pilot.subprocess, 'run') as commands:
            self.assertFalse(pilot.frontend_available('https://old.trycloudflare.com'))
            commands.assert_not_called()


class ControlsSyncTest(unittest.TestCase):
    def test_default_owner_admin_and_saved_buttons_are_all_updated(self):
        url = 'https://new.trycloudflare.com'
        with patch.object(pilot, 'docker', return_value='1001|23\n2001|24\n'), patch.object(
            pilot, 'telegram', return_value={'web_app': {'url': url}}) as telegram:
            pilot.sync_controls({'YOLCHI_OWNER_ID':'1001'}, url)
            methods = [call.args[1] for call in telegram.call_args_list]
            self.assertEqual(methods.count('setChatMenuButton'), 3)
            gets = [call.args[2] for call in telegram.call_args_list if call.args[1] == 'getChatMenuButton']
            self.assertEqual(gets, [{}, {'chat_id':1001}, {'chat_id':2001}])
            edits = [call.args[2] for call in telegram.call_args_list if call.args[1] == 'editMessageReplyMarkup']
            self.assertEqual([edit['chat_id'] for edit in edits], [1001,2001])
            self.assertEqual(edits[0]['reply_markup']['inline_keyboard'][1][0]['callback_data'],'mini_app_recover')
            self.assertEqual(len(edits[1]['reply_markup']['inline_keyboard']),1)
            self.assertTrue(all(edit['reply_markup']['inline_keyboard'][0][0]['web_app']['url'] == url for edit in edits))

    def test_active_user_without_menu_is_updated_and_missing_user_does_not_block_others(self):
        url = 'https://new.trycloudflare.com'
        def response(environment, method, body, **kwargs):
            if method == 'setChatMenuButton' and body.get('chat_id') == 2002:
                raise RuntimeError('Telegram setChatMenuButton HTTP 400')
            return {'web_app': {'url': url}}
        with patch.object(pilot, 'docker', return_value='2001|24\n2002|0\n2003|0\n'), patch.object(pilot, 'telegram', side_effect=response) as telegram:
            pilot.sync_controls({'YOLCHI_OWNER_ID':'1001'}, url)
            sets = [call.args[2].get('chat_id') for call in telegram.call_args_list if call.args[1] == 'setChatMenuButton']
            self.assertEqual(sets, [None,1001,2001,2002,2003])
            gets = [call.args[2].get('chat_id') for call in telegram.call_args_list if call.args[1] == 'getChatMenuButton']
            self.assertEqual(gets, [None,1001,2001,2003])
            edits = [call.args[2]['message_id'] for call in telegram.call_args_list if call.args[1] == 'editMessageReplyMarkup']
            self.assertEqual(edits,[24])

    def test_stale_default_menu_is_not_reported_as_synchronized(self):
        def response(environment, method, body, **kwargs):
            return {'web_app': {'url': 'https://old.trycloudflare.com' if body == {} else 'https://new.trycloudflare.com'}}
        with patch.object(pilot, 'docker', return_value=''), patch.object(pilot, 'telegram', side_effect=response):
            with self.assertRaisesRegex(RuntimeError, 'menu address'):
                pilot.sync_controls({'YOLCHI_OWNER_ID':'1001'}, 'https://new.trycloudflare.com')


class ProxyTrustTest(unittest.TestCase):
    def test_only_current_tunnel_ips_are_written_and_recreation_refreshes_them(self):
        with tempfile.TemporaryDirectory() as directory:
            config=Path(directory)/'compose.pilot.yml'
            config.write_text('services:\n  app:\n    environment:\n      YOLCHI_MINI_APP_URL: https://test.trycloudflare.com\n')
            networks={'network':{'IPAddress':'172.22.0.6'}}
            with patch.object(pilot,'PILOT',config),patch.object(pilot,'docker',side_effect=lambda *args:json.dumps(networks)):
                self.assertEqual(pilot.sync_proxy_settings(),'172.22.0.6')
                self.assertIn('YOLCHI_TRUSTED_PROXY_IPS: "172.22.0.6"',config.read_text())
                networks['network']['IPAddress']='172.22.0.9'
                pilot.sync_proxy_settings()
                self.assertNotIn('172.22.0.6',config.read_text())
                self.assertIn('172.22.0.9',config.read_text())
                self.assertEqual(config.read_text().count('YOLCHI_TRUSTED_PROXY_IPS:'),1)


class PilotHttpsRecoveryTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.local = self.root / '.local'
        self.local.mkdir()
        self.pilot = self.root / 'compose.pilot.yml'
        self.state = self.local / 'pilot-https-state.json'
        self.old = 'https://old.trycloudflare.com'
        self.new = 'https://new.trycloudflare.com'
        self.pilot.write_text('services:\n  app:\n    environment:\n      YOLCHI_MINI_APP_URL: ' + self.old + '\n')
        for name, value in [('ROOT', self.root), ('LOCAL', self.local), ('PILOT', self.pilot), ('STATE', self.state)]:
            self.mock(name, value)
        self.available = {'http://127.0.0.1:8088/', self.old}
        self.mock('frontend_available', side_effect=lambda url: url in self.available)
        self.dns = self.mock('dns_ready', return_value=True)
        self.docker = self.mock('docker', return_value=json.dumps(['YOLCHI_MINI_APP_URL=' + self.old]))
        self.compose = self.mock('compose', return_value=json.dumps({'services': {'app': {'environment': {}}}}))
        self.sync = self.mock('sync_controls')
        self.mock('sync_proxy_settings', return_value='')
        sleep = patch.object(pilot.time, 'sleep')
        sleep.start()
        self.addCleanup(sleep.stop)
        logs = patch.object(pilot.subprocess, 'run', return_value=subprocess.CompletedProcess(
            [], 0, stdout=self.new, stderr=''))
        self.logs = logs.start()
        self.addCleanup(logs.stop)

    def mock(self, name, *args, **kwargs):
        mocked = patch.object(pilot, name, *args, **kwargs)
        result = mocked.start()
        self.addCleanup(mocked.stop)
        return result

    def test_healthy_synchronized_tunnel_is_left_running(self):
        self.state.write_text(json.dumps({'url': self.old, 'controls_version': pilot.CONTROLS_VERSION, 'proxy_ips':'', 'checked_at': time.time()}))
        pilot.recover()
        self.docker.assert_not_called()
        self.compose.assert_not_called()
        self.sync.assert_not_called()

    def test_healthy_url_finishes_menu_synchronization_without_restarting_app(self):
        pilot.recover()
        self.sync.assert_called_once_with({}, self.old)
        self.compose.assert_called_once_with('config', '--format', 'json')
        self.assertEqual(json.loads(self.state.read_text())['url'], self.old)

    def test_manual_repair_resynchronizes_even_when_tunnel_is_healthy(self):
        self.state.write_text(json.dumps({'url': self.old, 'controls_version': pilot.CONTROLS_VERSION, 'proxy_ips':'', 'checked_at': time.time()}))
        self.assertEqual(pilot.recover(force=True), self.old)
        self.sync.assert_called_once_with({}, self.old)
        self.dns.assert_called_once_with(self.old)

    def test_old_control_version_is_updated(self):
        self.state.write_text(json.dumps({'url': self.old, 'controls_version': 2}))
        pilot.recover()
        self.sync.assert_called_once_with({}, self.old)

    def test_running_tunnel_is_reused_when_configured_url_is_expired(self):
        self.available = {'http://127.0.0.1:8088/', self.new}
        pilot.recover()
        self.assertNotIn(('restart', pilot.CONTAINER), [call.args for call in self.docker.call_args_list])
        self.sync.assert_called_once_with({}, self.new)

    def test_expired_tunnel_updates_url_app_and_controls(self):
        self.available = {'http://127.0.0.1:8088/', self.new}
        self.logs.side_effect = [
            subprocess.CompletedProcess([], 0, stdout=self.old, stderr=''),
            subprocess.CompletedProcess([], 0, stdout='', stderr=self.new),
        ]
        pilot.recover()
        self.docker.assert_any_call('restart', pilot.CONTAINER)
        self.compose.assert_any_call('up', '-d', '--no-deps', '--no-build', 'app')
        self.sync.assert_called_once_with({}, self.new)
        self.assertIn(self.new, self.pilot.read_text())
        self.assertEqual(json.loads(self.state.read_text())['url'], self.new)

    def test_interrupted_menu_update_is_retried_before_marking_synchronized(self):
        self.available = {'http://127.0.0.1:8088/', self.new}
        self.sync.side_effect = RuntimeError('Telegram unavailable')
        with self.assertRaises(RuntimeError):
            pilot.recover()
        self.assertFalse(self.state.exists())
        self.sync.side_effect = None
        self.docker.return_value = json.dumps(['YOLCHI_MINI_APP_URL=' + self.new])
        pilot.recover()
        self.assertEqual(self.sync.call_count, 2)
        self.assertEqual(json.loads(self.state.read_text())['url'], self.new)

    def test_unavailable_new_tunnel_does_not_replace_current_settings(self):
        self.available = {'http://127.0.0.1:8088/'}
        before = self.pilot.read_text()
        with self.assertRaises(RuntimeError):
            pilot.recover()
        self.assertEqual(self.pilot.read_text(), before)
        self.sync.assert_not_called()
        self.compose.assert_not_called()

    def test_unavailable_local_app_does_not_restart_tunnel(self):
        self.available = set()
        with self.assertRaises(RuntimeError):
            pilot.recover()
        self.docker.assert_not_called()
        self.sync.assert_not_called()

    def test_unpublished_dns_is_not_cached_by_an_early_http_probe(self):
        self.available = {'http://127.0.0.1:8088/', self.new}
        self.dns.return_value = False
        with self.assertRaises(RuntimeError):
            pilot.recover()
        pilot.frontend_available.assert_any_call(self.old)
        self.assertNotIn(((self.new,), {}), pilot.frontend_available.call_args_list)
        self.assertIn(self.old, self.pilot.read_text())
        self.sync.assert_not_called()

    def test_one_failed_public_probe_does_not_replace_a_working_tunnel(self):
        self.state.write_text(json.dumps({'url': self.old, 'controls_version': pilot.CONTROLS_VERSION, 'proxy_ips':'', 'checked_at': time.time()}))
        pilot.frontend_available.side_effect = [True, False, True]
        pilot.recover()
        self.docker.assert_not_called()
        self.sync.assert_not_called()


class RecoveryCycleTest(unittest.TestCase):
    def setUp(self):
        self.environment = {'YOLCHI_OWNER_ID':'1001'}
        self.job = {'id':9,'actor':1001,'status_message_id':77,'delivery_message_id':None}
        self.mocks = {}
        for name, value in [('ensure_docker', True),('network_available',True),('ensure_local_app',True),
                            ('pending_recovery',self.job),('recover','https://new.trycloudflare.com'),
                            ('finish_recovery',True),('database',''),
                            ('compose',json.dumps({'services':{'app':{'environment':self.environment}}}))]:
            patcher=patch.object(pilot,name,return_value=value)
            self.mocks[name]=patcher.start()
            self.addCleanup(patcher.stop)

    def test_offline_waits_without_rotating_tunnel_or_consuming_job(self):
        self.mocks['network_available'].return_value=False
        pilot.cycle()
        self.mocks['pending_recovery'].assert_not_called()
        self.mocks['recover'].assert_not_called()
        self.mocks['database'].assert_not_called()

    def test_internet_return_retries_the_durable_request_and_completes_it(self):
        self.mocks['network_available'].side_effect=[False,True]
        pilot.cycle()
        pilot.cycle()
        self.mocks['recover'].assert_called_once_with(force=True)
        self.mocks['finish_recovery'].assert_called_once_with(self.job,self.environment,'https://new.trycloudflare.com')
        self.assertIn("state='RUNNING'",self.mocks['database'].call_args.args[0])

    def test_failed_request_keeps_a_durable_reason_for_next_cycle(self):
        self.mocks['recover'].side_effect=RuntimeError('Mini App DNS is not ready yet')
        with self.assertRaises(RuntimeError): pilot.cycle()
        self.assertIn('last_error',self.mocks['database'].call_args.args[0])
        self.mocks['finish_recovery'].assert_not_called()
        self.mocks['recover'].side_effect=None
        self.mocks['recover'].return_value='https://new.trycloudflare.com'
        pilot.cycle()
        self.mocks['finish_recovery'].assert_called_once()

    def test_automatic_recovery_runs_without_a_button_request(self):
        self.mocks['pending_recovery'].return_value=None
        pilot.cycle()
        self.mocks['recover'].assert_called_once_with(force=False)
        self.mocks['finish_recovery'].assert_not_called()

    def test_docker_start_or_unready_app_does_not_consume_requests(self):
        self.mocks['ensure_docker'].return_value=False
        pilot.cycle()
        self.mocks['pending_recovery'].assert_not_called()
        self.mocks['ensure_docker'].return_value=True
        self.mocks['ensure_local_app'].return_value=False
        pilot.cycle()
        self.mocks['pending_recovery'].assert_not_called()


class RecoveryHostTest(unittest.TestCase):
    def test_docker_is_opened_once_while_it_starts(self):
        with patch.object(pilot,'_next_docker_start',0),patch.object(pilot.subprocess,'run',side_effect=[
            subprocess.TimeoutExpired('docker',8),subprocess.CompletedProcess([],0),
            subprocess.TimeoutExpired('docker',8)]) as commands:
            self.assertFalse(pilot.ensure_docker())
            self.assertFalse(pilot.ensure_docker())
            opens=[call.args[0] for call in commands.call_args_list if call.args[0][0]=='/usr/bin/open']
            self.assertEqual(opens,[['/usr/bin/open','-gj','-a','Docker']])

    def test_unavailable_app_is_restarted_and_then_checked(self):
        with patch.object(pilot,'_next_app_restart',0),patch.object(pilot,'frontend_available',side_effect=[False,False,False,True]),patch.object(pilot.time,'sleep'),patch.object(pilot,'compose') as compose,patch.object(pilot,'docker') as docker:
            self.assertTrue(pilot.ensure_local_app())
            compose.assert_called_once_with('up','-d','--no-build','postgres','app')
            docker.assert_called_once_with('restart',pilot.APP_CONTAINER)

    def test_result_edits_the_original_message_without_sending_duplicates(self):
        job={'id':9,'actor':1001,'status_message_id':77}
        with patch.object(pilot,'telegram') as telegram,patch.object(pilot,'database') as database:
            self.assertTrue(pilot.finish_recovery(job,{'YOLCHI_OWNER_ID':'1001'},'https://new.trycloudflare.com'))
            self.assertEqual(telegram.call_args.args[1],'editMessageText')
            message=telegram.call_args.args[2]
            self.assertEqual(message['message_id'],77)
            self.assertEqual(message['reply_markup']['inline_keyboard'][0][0]['text'],'Tiklandi — ochish')
            self.assertIn("state='DONE'",database.call_args.args[0])

    def test_command_waits_for_the_durable_status_message(self):
        with patch.object(pilot,'telegram') as telegram,patch.object(pilot,'database') as database:
            self.assertFalse(pilot.finish_recovery({'id':1,'actor':1001}, {},'https://new.trycloudflare.com'))
            telegram.assert_not_called()
            database.assert_not_called()


if __name__ == '__main__':
    unittest.main()
