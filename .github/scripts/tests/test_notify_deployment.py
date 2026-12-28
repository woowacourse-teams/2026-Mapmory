"""Offline integration tests: real git history, mocked GitHub; no cloud requests."""
import importlib.util
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SPEC = importlib.util.spec_from_file_location('notify', Path(__file__).parents[1] / 'notify-deployment.py')
m = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(m)


class CollectionTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.cwd = os.getcwd()
        os.chdir(self.temp.name)
        self.git('init', '-q', '-b', 'release')
        self.git('config', 'user.name', 'Test')
        self.git('config', 'user.email', 'test@example.invalid')
        self.base = self.commit('base', 'base')
        self.git('checkout', '-qb', 'develop')
        self.a = self.commit('a', 'feature A')
        self.b = self.commit('b', 'feature B')
        self.prs = {}
        self.pr_commits = {}
        self.previous = None
        self.calls = []
        self.env = dict(DEPLOY_BRANCH='backend-release', DEPLOY_WORKFLOW='backend-prod-cd.yml',
                        DEPLOY_SOURCE_REF='develop', DEPLOY_INITIAL_BASE_SHA=self.base)

    def tearDown(self):
        os.chdir(self.cwd)
        self.temp.cleanup()

    def git(self, *args):
        return m.git(*args)

    def commit(self, file, message):
        Path(file).write_text(message)
        self.git('add', file)
        self.git('commit', '-qm', message)
        return self.git('rev-parse', 'HEAD')

    def pr(self, n, commits, branch='backend-develop', head='feature'):
        pr = dict(number=n, title=f'PR {n}', body=f'body {n}', merged_at='date',
                  merge_commit_sha=commits[-1], html_url=f'https://github.com/o/r/pull/{n}',
                  base={'ref': branch, 'repo': {'full_name': 'o/r'}}, head={'ref': head})
        self.pr_commits[n] = [{'sha': c} for c in commits]
        for c in commits:
            self.prs.setdefault(c, []).append(pr)
        return pr

    def gh(self, path):
        self.calls.append(path)
        if '/workflows/' in path:
            return {'workflow_runs': [self.previous] if self.previous else []}
        if path.startswith('/commits/'):
            return self.prs.get(path.split('/')[2], [])
        if path.startswith('/pulls/'):
            return self.pr_commits[int(path.split('/')[2])]
        raise AssertionError(path)

    def collect(self):
        return m.collect_changes(self.gh, 'o/r', dict(id=2, run_number=2,
                                 head_sha=self.git('rev-parse', 'HEAD')), self.env)

    def test_first_production_baseline_and_cherry_pick(self):
        self.pr(1, [self.a]); self.pr(2, [self.b])
        self.git('checkout', '-q', 'release')
        self.commit('ops', 'runtime config')
        self.git('cherry-pick', '-x', self.a)
        entries, notes, url = self.collect()
        self.assertEqual([e['number'] for e in entries], [None, 1])
        self.assertEqual(entries[-1]['body'], 'body 1')
        self.assertIn(self.base, url)
        self.assertTrue(any('기존 배포' in n for n in notes))
        self.assertNotIn(2, [e['number'] for e in entries])

    def test_previous_success_excludes_already_deployed_patch(self):
        self.pr(1, [self.a]); self.pr(2, [self.b])
        self.git('checkout', '-q', 'release')
        self.commit('ops', 'runtime config')
        self.git('cherry-pick', self.a)
        deployed = self.git('rev-parse', 'HEAD')
        self.previous = dict(id=1, run_number=1, head_sha=deployed)
        self.git('merge', '--no-ff', '-m', 'promote development', 'develop')
        entries, _, url = self.collect()
        self.assertEqual([e['number'] for e in entries], [2])
        self.assertIn(deployed, url)

    def test_partial_pr_and_release_container(self):
        self.pr(1, [self.a, self.b])
        self.pr(3, [self.a], 'backend-release', 'release/batch')
        self.git('checkout', '-q', 'release')
        self.commit('ops', 'runtime config')
        self.git('cherry-pick', self.a)
        entries, _, _ = self.collect()
        e = next(e for e in entries if e['number'] == 1)
        self.assertEqual(e['body'], '')
        self.assertIn('일부 반영', e['title'])
        self.assertNotIn(3, [e['number'] for e in entries])

    def test_more_than_forty_commits_and_development(self):
        for n in range(45):
            c = self.commit(f'file{n}', f'change {n}')
            self.pr(n + 10, [c])
        self.env.update(DEPLOY_BRANCH='backend-develop', DEPLOY_WORKFLOW='backend-cd.yml')
        entries, _, _ = self.collect()
        self.assertEqual(len(entries), 47)
        self.assertEqual(entries[-1]['number'], 54)
        self.assertIn('backend-cd.yml', self.calls[0])

    def test_modified_cherry_pick_does_not_summarize_full_body(self):
        self.pr(1, [self.a])
        self.git('checkout', '-q', 'release')
        modified = self.commit('a', f'changed implementation\n\n(cherry picked from commit {self.a})')
        entries, _, _ = self.collect()
        e = next(e for e in entries if e['number'] == 1)
        self.assertEqual(e['body'], '')
        self.assertIn('일부 반영', e['title'])

    def test_pagination(self):
        calls = []
        def api(path):
            calls.append(path)
            return list(range(100)) if '&page=1' in path else [100]
        self.assertEqual(len(list(m.pages(api, '/pulls/1/commits'))), 101)
        self.assertEqual(len(calls), 2)

    def test_rewritten_history_fails_closed(self):
        self.env['DEPLOY_INITIAL_BASE_SHA'] = self.b
        self.git('checkout', '-q', 'release')
        self.commit('ops', 'runtime config')
        with self.assertRaises(subprocess.CalledProcessError):
            self.collect()

    def test_result_messages_and_no_body_fallback(self):
        current = dict(head_sha=self.a, html_url='https://github.com/o/r/actions/runs/2',
                       deployment_seconds=125)
        env = dict(GITHUB_REPOSITORY='o/r', GITHUB_ACTOR='test', DEPLOY_ENVIRONMENT='운영')
        for status, label in [('success', '성공'), ('failure', '실패'), ('cancelled', '취소')]:
            env['DEPLOY_RESULT'] = status
            p = m.build_payload(current, [], [], 'https://github.com/o/r', {}, env)
            self.assertIn(label, p['embeds'][0]['title'])
            self.assertIn('2분 5초', p['embeds'][0]['description'])
            self.assertEqual(p['allowed_mentions'], {'parse': []})
        self.assertEqual(m.summarize([dict(number=1, body='')], 'unused'), {})


if __name__ == '__main__':
    unittest.main()
