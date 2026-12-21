"""고정 이름 upsert. --apply 없으면 조회·계획만 출력. boto3 필요."""
import argparse
import json
import boto3

p = argparse.ArgumentParser()
p.add_argument('--apply', action='store_true')
p.add_argument('--region', default='ap-northeast-2')
p.add_argument('--topic-arn', required=True)
p.add_argument('--dashboard', default='mapmory-prod-v2')
a = p.parse_args()
c = boto3.client('cloudwatch', region_name=a.region)
namespace = 'Mapmory/Backend'
prefix = 'mapmory-prod-renderer-task-'
specs = [
    ('video-failed', 'renderer_video_failed_5m', 'video', 1, 1, 'GreaterThanOrEqualToThreshold', 'notBreaching'),
    ('video-pending', 'renderer_video_oldest_pending', 'video', 900, 5, 'GreaterThanThreshold', 'missing'),
    ('video-stuck', 'renderer_video_oldest_running', 'video', 900, 1, 'GreaterThanThreshold', 'missing'),
    ('thumbnail-failed', 'renderer_thumbnail_failed_10m', 'thumbnail', 3, 1, 'GreaterThanOrEqualToThreshold', 'notBreaching'),
    ('thumbnail-backlog', 'renderer_thumbnail_backlog', 'thumbnail', 0, 30, 'GreaterThanThreshold', 'missing'),
    ('video-heartbeat', 'renderer_worker_heartbeat', 'video', 1, 10, 'LessThanThreshold', 'breaching'),
    ('thumbnail-heartbeat', 'renderer_worker_heartbeat', 'thumbnail', 1, 10, 'LessThanThreshold', 'breaching'),
]
metrics = [('영상 워커 생존', ['renderer_worker_heartbeat'], 'video'),
           ('썸네일 워커 생존', ['renderer_worker_heartbeat'], 'thumbnail'),
           ('영상 결과 · 최근 5분 확정 건수', ['renderer_video_completed_5m', 'renderer_video_failed_5m'], 'video'),
           ('영상 작업 대기·진행', ['renderer_video_pending', 'renderer_video_rendering'], 'video'),
           ('영상 최장 대기·처리 시간(초)', ['renderer_video_oldest_pending', 'renderer_video_oldest_running'], 'video'),
           ('영상 렌더링 시간(초)', ['renderer_video_duration_avg', 'renderer_video_duration_max'], 'video'),
           ('썸네일 포기 · 최근 10분', ['renderer_thumbnail_failed_10m'], 'thumbnail'),
           ('썸네일 backlog · 1시간 이상 누락', ['renderer_thumbnail_backlog'], 'thumbnail'),
           ('썸네일 결과 · 프로세스 누적', ['renderer_thumbnail_created_total', 'renderer_thumbnail_attached_existing_total', 'renderer_thumbnail_given_up_total', 'renderer_thumbnail_undecodable_total'], 'thumbnail')]
account = boto3.client('sts', region_name=a.region).get_caller_identity()['Account']
body = json.loads(c.get_dashboard(DashboardName=a.dashboard)['DashboardBody'])
# 이 스크립트 소유 위젯만 고정 제목으로 교체한다.
body['widgets'] = [w for w in body['widgets'] if not w.get('properties', {}).get('title', '').startswith('렌더러 계측 · ')]
for widget in body['widgets']:
    if widget['type'] == 'alarm':
        widget['properties']['alarms'] = list(dict.fromkeys(widget['properties'].get('alarms', []) + [f'arn:aws:cloudwatch:{a.region}:{account}:alarm:{prefix}{item[0]}' for item in specs]))
y = max((w['y'] + w['height'] for w in body['widgets']), default=0)
for i, (title, names, worker) in enumerate(metrics):
    body['widgets'].append({'type': 'metric', 'x': i % 2 * 12, 'y': y + i // 2 * 6, 'width': 12, 'height': 6,
                           'properties': {'title': '렌더러 계측 · ' + title, 'region': a.region, 'stat': 'Maximum', 'period': 60,
                                          'metrics': [[namespace, n, 'environment', 'prod', 'worker', worker] for n in names]}})
for name, metric, worker, threshold, periods, op, missing in specs:
    request = dict(AlarmName=prefix+name, Namespace=namespace, MetricName=metric,
                   Dimensions=[dict(Name='environment', Value='prod'), dict(Name='worker', Value=worker)],
                   Statistic='Maximum', Period=60, EvaluationPeriods=periods, DatapointsToAlarm=periods,
                   Threshold=threshold, ComparisonOperator=op, TreatMissingData=missing,
                   AlarmActions=[a.topic_arn], OKActions=[a.topic_arn], ActionsEnabled=True)
    print(request['AlarmName'])
    if a.apply:
        c.put_metric_alarm(**request)
if a.apply:
    result = c.put_dashboard(DashboardName=a.dashboard, DashboardBody=json.dumps(body))
    if result.get('DashboardValidationMessages'):
        raise RuntimeError(result['DashboardValidationMessages'])
print('적용 완료' if a.apply else '계획만 표시. 배포·지표 유입 검증 후 --apply로 적용합니다.')
