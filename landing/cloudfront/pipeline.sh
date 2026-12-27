#!/usr/bin/env bash
# landing-release 머지 -> 빌드/테스트 -> S3 업로드 -> CloudFront 캐시 비우기. setup.sh deploy 다음에 실행한다.
set -Eeuo pipefail
export AWS_PAGER=''
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
region=ap-northeast-2; export AWS_DEFAULT_REGION=$region
acct="$(aws sts get-caller-identity --query Account --output text)"
aws s3api head-bucket --bucket "mapmory-prod-artifacts-$acct" >/dev/null 2>&1 || {
  echo '맵모리 운영 계정이 아니에요. 멈춥니다.' >&2; exit 2; }
bucket="mapmory-landing-$acct"; artifacts=mapmory-prod-artifacts-$acct
project=mapmory-landing-prod-build; pipe=mapmory-landing-prod-pipeline
conn="$(aws codeconnections list-connections --query "Connections[?ConnectionName=='mapmory-github' && ConnectionStatus=='AVAILABLE'].ConnectionArn | [0]" --output text)"
[[ "$conn" == arn:* ]] || { echo 'GitHub 연결(mapmory-github)이 AVAILABLE이 아니에요.' >&2; exit 2; }
dist="$(aws cloudfront list-distributions --query "DistributionList.Items[?Comment=='Mapmory production landing'].Id | [0]" --output text)"
[[ "$dist" =~ ^[A-Z0-9]{8,}$ ]] || { echo '먼저 setup.sh deploy' >&2; exit 2; }
t='Key=Project,Value=mapmory Key=Environment,Value=prod Key=Purpose,Value=landing'

role() { # 이름 서비스 정책파일
  # shellcheck disable=SC2086
  aws iam get-role --role-name "$1" >/dev/null 2>&1 || aws iam create-role --role-name "$1" --tags $t \
    --assume-role-policy-document "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Effect\":\"Allow\",\"Principal\":{\"Service\":\"$2\"},\"Action\":\"sts:AssumeRole\",\"Condition\":{\"StringEquals\":{\"aws:SourceAccount\":\"$acct\"}}}]}" >/dev/null
  aws iam put-role-policy --role-name "$1" --policy-name landing --policy-document "file://$3"
}
cat > /tmp/build-policy.json <<EOF
{"Version":"2012-10-17","Statement":[
 {"Effect":"Allow","Action":["logs:CreateLogGroup","logs:CreateLogStream","logs:PutLogEvents"],"Resource":"arn:aws:logs:$region:$acct:log-group:/aws/codebuild/$project*"},
 {"Effect":"Allow","Action":["s3:GetObject","s3:GetObjectVersion","s3:PutObject"],"Resource":"arn:aws:s3:::$artifacts/mapmory-landing-prod/*"},
 {"Effect":"Allow","Action":"s3:PutObject","Resource":"arn:aws:s3:::$bucket/*"},
 {"Effect":"Allow","Action":"cloudfront:CreateInvalidation","Resource":"arn:aws:cloudfront::$acct:distribution/$dist"}]}
EOF
cat > /tmp/pipe-policy.json <<EOF
{"Version":"2012-10-17","Statement":[
 {"Effect":"Allow","Action":["s3:GetObject","s3:GetObjectVersion","s3:PutObject"],"Resource":"arn:aws:s3:::$artifacts/*"},
 {"Effect":"Allow","Action":["s3:GetBucketVersioning","s3:GetBucketLocation","s3:ListBucket"],"Resource":"arn:aws:s3:::$artifacts"},
 {"Effect":"Allow","Action":["codeconnections:UseConnection","codestar-connections:UseConnection"],"Resource":["$conn","${conn/codeconnections/codestar-connections}"]},
 {"Effect":"Allow","Action":["codebuild:StartBuild","codebuild:BatchGetBuilds"],"Resource":"arn:aws:codebuild:$region:$acct:project/$project"}]}
EOF
# CodePipeline은 산출물 폴더 이름을 파이프라인 이름 앞 20자로 줄인다.
sed -i "s#/mapmory-landing-prod/\*#/${pipe:0:20}/*#" /tmp/build-policy.json
role mapmory-landing-codebuild-role codebuild.amazonaws.com /tmp/build-policy.json
role mapmory-landing-codepipeline-role codepipeline.amazonaws.com /tmp/pipe-policy.json

jq -n --rawfile spec buildspec.yml --arg up "$(base64 -w0 upload.sh)" --arg b "$bucket" --arg d "$dist" --arg p "$project" --arg acct "$acct" '
{name:$p, description:"Mapmory landing build, S3 upload, CloudFront invalidation",
 source:{type:"CODEPIPELINE",buildspec:$spec}, artifacts:{type:"CODEPIPELINE"},
 environment:{type:"LINUX_CONTAINER",image:"aws/codebuild/standard:7.0",computeType:"BUILD_GENERAL1_SMALL",privilegedMode:false,
  environmentVariables:[{name:"VITE_GA_MEASUREMENT_ID",value:"G-MC93CZWLZF"},{name:"LANDING_BUCKET",value:$b},{name:"LANDING_DISTRIBUTION_ID",value:$d},{name:"UPLOAD_SH_B64",value:$up}]},
 serviceRole:"arn:aws:iam::\($acct):role/mapmory-landing-codebuild-role", timeoutInMinutes:15,
 logsConfig:{cloudWatchLogs:{status:"ENABLED",groupName:"/aws/codebuild/\($p)"}},
 tags:[{key:"Project",value:"mapmory"},{key:"Environment",value:"prod"},{key:"Purpose",value:"landing"}]}' > /tmp/project.json
retry() { local i; for i in 1 2 3 4 5; do "$@" && return 0; sleep 6; done; return 1; }  # 새 역할이 퍼질 시간
if [[ "$(aws codebuild batch-get-projects --names $project --query 'length(projects)' --output text)" == 0 ]]; then
  retry aws codebuild create-project --cli-input-json file:///tmp/project.json --query project.name --output text
else aws codebuild update-project --cli-input-json file:///tmp/project.json --query project.name --output text; fi

jq -n --arg c "$conn" --arg p "$project" --arg n "$pipe" --arg acct "$acct" --arg a "$artifacts" '
{pipeline:{name:$n,pipelineType:"V2",executionMode:"SUPERSEDED",version:1,
 roleArn:"arn:aws:iam::\($acct):role/mapmory-landing-codepipeline-role",artifactStore:{type:"S3",location:$a},
 stages:[
 {name:"Source",actions:[{name:"GitHub",namespace:"SourceVariables",runOrder:1,
  actionTypeId:{category:"Source",owner:"AWS",provider:"CodeStarSourceConnection",version:"1"},
  configuration:{ConnectionArn:$c,FullRepositoryId:"woowacourse-teams/2026-Mapmory",BranchName:"landing-release",DetectChanges:"true",OutputArtifactFormat:"CODE_ZIP"},
  outputArtifacts:[{name:"SourceArtifact"}]}]},
 {name:"BuildAndDeploy",actions:[{name:"BuildUploadInvalidate",runOrder:1,
  actionTypeId:{category:"Build",owner:"AWS",provider:"CodeBuild",version:"1"},
  configuration:{ProjectName:$p,EnvironmentVariables:"[{\"name\":\"SOURCE_COMMIT_ID\",\"value\":\"#{SourceVariables.CommitId}\",\"type\":\"PLAINTEXT\"}]"},
  inputArtifacts:[{name:"SourceArtifact"}]}]}]},
 tags:[{key:"Project",value:"mapmory"},{key:"Environment",value:"prod"},{key:"Purpose",value:"landing"}]}' > /tmp/pipeline.json
if aws codepipeline get-pipeline --name $pipe >/dev/null 2>&1; then
  jq '{pipeline}' /tmp/pipeline.json > /tmp/pipeline-u.json; aws codepipeline update-pipeline --cli-input-json file:///tmp/pipeline-u.json --query pipeline.name --output text
else retry aws codepipeline create-pipeline --cli-input-json file:///tmp/pipeline.json --query pipeline.name --output text; fi
echo "완료: $pipe. 만들면 첫 실행이 자동으로 시작돼요."
