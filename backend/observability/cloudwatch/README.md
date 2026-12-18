# CloudWatch 설정

이 폴더는 CloudWatch 설정을 코드로 관리한다(#740).

| 파일 | 적용하는 곳 | 적용 방법 |
|---|---|---|
| `agent.json.tmpl`, `prometheus.yaml.tmpl` | EC2의 CloudWatch Agent | 배포할 때 `scripts/apply-cloudwatch-agent.sh`가 자동으로 적용한다 |
| `alarms.sh` | CloudWatch 알람 | 사람이 CloudShell에서 실행한다 |
| `dashboard.json.tmpl`, `dashboard.sh` | `mapmory-<env>-v2` 대시보드 | 사람이 CloudShell에서 실행한다 |

공개 저장소라 계정 번호, ARN, 인스턴스 ID는 저장소에 두지 않는다. 스크립트는 실행할 때마다 이 값을 AWS에서 읽는다.
- 계정 번호: `sts get-caller-identity`
- 인스턴스 ID: EC2 Name 태그
- 루트 디스크의 device·fstype: 지금 들어오는 `disk_used_percent` 지표
- 알림 대상: `mapmory-<env>-application-error` 알람의 SNS 주제

`scripts/tests/cloudwatch-alarms-dashboard-test.sh`는 이 폴더에 12자리 숫자나 인스턴스 ID가 들어오면 실패한다.

## 언제 실행하나

- 알람 조건이나 대시보드를 바꾸는 PR이 머지된 뒤
- **EC2를 교체한 뒤.** 알람과 대시보드는 인스턴스 ID를 가리키므로 새 서버를 보도록 다시 실행해야 한다. 새 서버에서 Agent가 지표를 보낸 뒤에 실행한다. 최근 3시간 안에 들어온 루트 디스크 지표를 찾아야 하기 때문이다.

## 실행

AWS 콘솔의 CloudShell에서 **서울 리전(ap-northeast-2)** 으로 실행한다. 스크립트는 리전을 `ap-northeast-2`로 고정해 쓴다.

```bash
git clone --depth 1 -b backend-develop https://github.com/woowacourse-teams/2026-Mapmory.git
cd 2026-Mapmory/backend/observability/cloudwatch
jq --version || sudo dnf install -y jq

./alarms.sh dev --dry-run      # 만들 알람 정의만 출력한다
./alarms.sh dev                # 계정·리전·대상을 보여 주고 y를 받은 뒤 적용한다
./dashboard.sh dev --dry-run
./dashboard.sh dev
```

prod는 `dev` 자리에 `prod`를 쓴다. prod RDS는 이름이 `mapmory-db`라 대시보드는 `./dashboard.sh prod --db-id mapmory-db`로 만든다. 순서는 `alarms.sh` → `dashboard.sh`다. 대시보드의 알람 위젯이 알람을 가리키기 때문이다.

| 옵션 | 뜻 |
|---|---|
| `--dry-run` | AWS에서 읽기만 하고 쓰지 않는다. 만들 내용을 출력한다 |
| `--yes` | 확인을 묻지 않는다 |
| `--name-tag <값>` | EC2를 찾을 Name 태그. 기본값은 `ec2-mapmory-<env>-new` |
| `--db-id <값>` | (`dashboard.sh`) RDS 식별자. 기본값은 `mapmory-<env>-db`. 있는지 확인한 뒤 쓴다 |

다음 경우에는 아무것도 쓰지 않고 멈춘다.
- Name 태그가 같고 실행 중인 인스턴스가 0개거나 2개 이상이다
- 최근 3시간 안에 들어온 루트 디스크 지표가 정확히 1개가 아니다
- `application-error` 알람이나 그 SNS 알림 대상이 없다
- RDS `mapmory-<env>-db`가 없다

## 필요한 권한

| 권한 | 쓰는 곳 |
|---|---|
| `sts:GetCallerIdentity` | 계정 번호 |
| `ec2:DescribeInstances` | 인스턴스 ID |
| `cloudwatch:ListMetrics` | 루트 디스크 device·fstype |
| `cloudwatch:DescribeAlarms` | SNS 알림 대상, 바꾸지 않는 알람의 조건 출력 |
| `cloudwatch:PutMetricAlarm` | `alarms.sh` |
| `cloudwatch:PutCompositeAlarm` | `alarms.sh`의 `google-calls-spike` |
| `cloudwatch:TagResource` | `google-calls-*` 알람을 만들 때 필수 태그 붙이기 |
| `rds:DescribeDBInstances` | `dashboard.sh`의 RDS 확인 |
| `cloudwatch:PutDashboard` | `dashboard.sh` |

## 관리하는 알람

기준은 ADR 0031 3절이고, 숫자는 `alarms.sh` 맨 위 변수에 모여 있다. 설명이 `[깨움]`이면 사람을 깨워야 하는 증상, `[참고]`면 오류 예산이 새는 신호나 원인이다. 알림 채널은 아직 하나라 이 표시로만 구분한다.

| 알람 | 조건 | 데이터 없음 | 알림 |
|---|---|---|---|
| `metrics-missing` [깨움] | `hikaricp_connections_max` SampleCount < 1, 300초 × 2 | 경보 | 경보·정상 |
| `api-5xx-count` [깨움] | 5xx(`/api/v1`·`v2`) Sum ≥ 3, 600초(최근 10분) | 정상 취급 | 경보·정상 |
| `api-5xx-ratio` | 최근 1시간 요청 30건 이상이고 5xx 비율 > 5% | 정상 취급 | 경보·정상 |
| `api-read-latency` | 최근 1시간 조회(`slo_class=read`) 성공 요청 30건 이상이고 0.3초를 넘긴 비율 > 5% | 정상 취급 | 경보·정상 |
| `api-write-latency` | 최근 1시간 저장(`slo_class=write`) 성공 요청 10건 이상이고 2초를 넘긴 비율 > 10% | 정상 취급 | 경보·정상 |
| `db-connection-pending` | `hikaricp_connections_pending` Maximum ≥ 1, 60초, 5개 중 3개 | 정상 취급 | 경보·정상 |
| `cache-bypass` | `mapmory_deployment_cache_bypass` Minimum ≥ 1, 300초 × 6(30분) | 정상 취급 | 경보·정상 |
| `ec2-cpu-usage-high` | CPUUtilization Average ≥ 80, 300초 × 3 | 판단 안 함 | 경보·정상 |
| `ec2-memory-usage-high` | mem_used_percent Average ≥ 85, 300초 × 3 | 판단 안 함 | 경보·정상 |
| `ec2-disk-usage-high` | disk_used_percent(/) Average ≥ 80, 300초 × 3 | 판단 안 함 | 경보·정상 |
| `ec2-status-check-failed` | StatusCheckFailed Maximum ≥ 1, 300초 × 1 | 경보 | 경보·정상 |
| `google-calls-spike` (복합) | `google-calls-anomaly` AND `google-calls-volume` | — | 경보·정상 |
| └ `google-calls-anomaly` | Google 호출 수(5분 합) > 이상 탐지 밴드 위쪽(폭 2) | 정상 취급 | 없음 |
| └ `google-calls-volume` | Google 호출 수(5분 합) ≥ 15 | 정상 취급 | 없음 |

"최근 10분", "최근 1시간"은 슬라이딩이다. CloudWatch는 매분 알람을 평가하고, 그때마다 지난 구간 전체를 다시 본다.

지연 알람은 SLO 카운터(`http_server_requests_slo_total`)로 계산한다. 기준 안에 끝난 수는 `Sum(le=기준)`, 전체는 `Sum(le=+Inf)`이고, 넘긴 비율은 `1 - 둘의 비`다. 성공한 요청만 센다. 실패는 5xx 알람이 맡는다. 앱이 기동할 때 read·write 카운터를 0으로 미리 만들므로 요청이 없어도 0이 들어와 알람은 `OK`다.

5xx 비율의 분모는 SLO 카운터가 아니라 `http_server_requests_seconds_count`의 outcome 차원(`/api/v1`·`v2`)이다. SLO 카운터로 전체 요청을 만들면 slo_class 4 × outcome 3 = 지표 12개라, 알람 계산식의 지표 10개 한도를 넘는다.

알람마다 설명에 "울리면 무엇부터 볼지"를 한 줄 적었다. 알림 메일에도 이 설명이 나온다.

`cache-bypass`는 배포 캐시가 BYPASS로 남은 것을 잡는다. 슬롯은 BYPASS로 시작하고 배포·재부팅 스크립트가 단독 서비스를 확인한 뒤 NORMAL로 켠다(`backend/docs/deployment-cache-control.md` 4단계). 데이터 없음을 정상으로 두므로, 지표가 아직 없을 때 적용해도 `OK`로 보인다. 이 지표가 들어 있는 버전을 배포해 Agent 설정이 다시 적용된 뒤에 `alarms.sh`를 실행하고, 대시보드 "캐시 모드 (BYPASS=1, NORMAL=0)"에 값이 그려지는지 본다.

Google 호출 수는 `http_client_requests_seconds_count`에서 `client_name`이 `places.googleapis.com`(장소 검색·선택)과 `geocode.googleapis.com`(사진 좌표 → 지역)인 것을 outcome 4개(SUCCESS·CLIENT_ERROR·SERVER_ERROR·UNKNOWN)에 걸쳐 더한 값이다. 서킷 브레이커나 한도에 막혀 실제로 나가지 않은 호출은 세지 않는다. 비용이 드는 것은 실제로 나간 호출이기 때문이다.
알람 하나 안에서는 이상 탐지 밴드 이탈과 다른 조건을 AND로 묶을 수 없다. 그래서 조건마다 알리지 않는 자식 알람을 두고, 복합 알람 `google-calls-spike`가 둘 다 `ALARM`일 때만 알린다. 호출이 적은 시간에는 밴드가 0 근처로 좁아져 몇 건만 와도 벗어나므로, 5분 15건 이상이라는 조건으로 그런 경보를 거른다. 밴드 아래로 벗어남(평소보다 적음)은 보지 않는다.
이상 탐지 모델은 알람을 만든 뒤 지난 지표로 학습한다. 밴드가 자리 잡기까지는 `google-calls-anomaly`가 `INSUFFICIENT_DATA`일 수 있고, 그동안 복합 알람은 울리지 않는다. 태그(Service·Role·ProjectTeam)는 알람을 처음 만들 때만 붙는다.

`application-error`, `api-5xx-rate`, `rds-free-storage-low`는 이 스크립트가 바꾸지 않는다. `alarms.sh`는 실행할 때마다 이 셋의 지금 조건을 표로 출력한다.

## 외부 헬스체크를 두지 않는 이유

밖에서 `/health`를 부르는 Route 53 헬스체크(`health-check.sh`, #765)는 쓰지 않기로 하고 지웠다(ADR 0031 2절).
Route 53 헬스체크 지표와 그 알람은 us-east-1에만 만들 수 있는데, 이 프로젝트 계정은 그 리전의 알람·SNS와 Route 53을 다룰 수 없다(2026-11-28 확인).
서버가 통째로 죽은 것은 지금처럼 `metrics-missing`(지표가 10분 끊기면 경보)으로 잡는다. 감지를 더 빠르게 하는 일은 EC2 안에서 `/health`를 불러 지표로 보내는 방식으로 따로 한다.

## 적용 확인

적용하고 10분쯤 지난 뒤, 관리하는 알람이 모두 `OK`인지 본다. `metrics-missing`은 판단에 10분(300초 × 2)이 걸린다.

새로 만든 알람은 `INSUFFICIENT_DATA`로 시작한다. 평가가 끝나 `OK`가 되면 정상 메일을 한 번 보낸다. EC2를 교체한 뒤 다시 실행했을 때나 Agent가 잠깐 끊겼다 돌아올 때도, `INSUFFICIENT_DATA`에서 `OK`로 바뀌면 같은 메일이 온다. 바로 앞에 경보 메일이 없었다면 정상 메일은 장애가 풀렸다는 뜻이 아니다.

```bash
aws cloudwatch describe-alarms --region ap-northeast-2 --alarm-name-prefix mapmory-dev- \
  --alarm-types MetricAlarm CompositeAlarm \
  --query '[MetricAlarms[].[AlarmName,StateValue], CompositeAlarms[].[AlarmName,StateValue]][]' --output table
```

알리는 알람은 복합 알람 `google-calls-spike` 하나뿐이고 자식 알람 둘은 알리지 않는다. 그래서 표에 `google-calls-spike`가 있는지 꼭 본다. 자식만 있고 복합 알람이 없으면 급증이 와도 아무 알림이 없다. 복합 알람의 알림이 Discord까지 가는지는 처음 한 번 상태를 바꿔 보고, 경보·정상 알림이 모두 온 것을 확인한 뒤 `OK`로 되돌린다.

```bash
aws cloudwatch set-alarm-state --region ap-northeast-2 --alarm-name mapmory-dev-google-calls-spike \
  --state-value ALARM --state-reason "알림 경로 확인"
aws cloudwatch set-alarm-state --region ap-northeast-2 --alarm-name mapmory-dev-google-calls-spike \
  --state-value OK --state-reason "알림 경로 확인 끝"
```

`INSUFFICIENT_DATA`가 남아 있으면 그 알람의 지표가 들어오는지 확인한다. 대시보드는 CloudWatch 콘솔에서 `mapmory-dev-v2`를 열어 빈 위젯이 없는지 본다. "썸네일 backlog (렌더러 서버)"는 렌더러 서버에 Agent를 설치하기 전까지 비어 있는 것이 맞다.
