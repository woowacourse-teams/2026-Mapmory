#!/usr/bin/env bash
# map-mory.com 랜딩을 S3 + CloudFront로 올린다. AWS CloudShell에서 실행한다.
#   bash setup.sh cert    인증서 신청, Cloudflare에 넣을 검증 레코드 출력
#   bash setup.sh deploy  인증서 발급 확인 뒤 S3, CloudFront 생성 (다시 실행해도 됨)
# 랜딩 파일은 pipeline.sh가 만드는 파이프라인이 올린다. EC2, API, DNS는 건드리지 않는다.
set -Eeuo pipefail
export AWS_PAGER=''
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
region=ap-northeast-2
acct="$(aws sts get-caller-identity --query Account --output text)"
bucket="mapmory-landing-$acct"
name=mapmory-landing
tags='Key=Project,Value=mapmory Key=Environment,Value=prod Key=Purpose,Value=landing'
tagjson='[{"Key":"Project","Value":"mapmory"},{"Key":"Environment","Value":"prod"},{"Key":"Purpose","Value":"landing"}]'
none() { [[ -z "$1" || "$1" == None ]]; }

echo "AWS 계정: $acct"
aws s3api head-bucket --bucket "mapmory-prod-artifacts-$acct" >/dev/null 2>&1 || {
  echo '맵모리 운영 계정이 아니에요. 멈춥니다.' >&2; exit 2; }

cert_arn() {
  aws acm list-certificates --region us-east-1 --certificate-statuses ISSUED PENDING_VALIDATION \
    --query "CertificateSummaryList[?DomainName=='map-mory.com'].CertificateArn | [0]" --output text
}

case "${1:-}" in
cert)
  arn="$(cert_arn)"
  if none "$arn"; then
    # shellcheck disable=SC2086
    arn="$(aws acm request-certificate --region us-east-1 --domain-name map-mory.com \
      --subject-alternative-names www.map-mory.com --validation-method DNS --tags $tags --query CertificateArn --output text)"
    sleep 8
  fi
  echo; echo '아래 CNAME 2개를 Cloudflare DNS에 추가하세요. 프록시는 끄고 "DNS only"(회색 구름)로 두세요.'
  aws acm describe-certificate --region us-east-1 --certificate-arn "$arn" \
    --query 'Certificate.DomainValidationOptions[].ResourceRecord.[Name,Value]' --output text |
    while read -r n v; do printf '\n이름: %s\n대상: %s\n' "$n" "$v"; done
  echo; echo '추가한 뒤: bash setup.sh deploy'
  ;;
deploy)
  arn="$(cert_arn)"
  ! none "$arn" || { echo '먼저 bash setup.sh cert 를 실행하세요' >&2; exit 2; }
  echo '[1/5] 인증서 발급 기다리기 (보통 몇 분)'
  aws acm wait certificate-validated --region us-east-1 --certificate-arn "$arn" || {
    echo '아직 발급되지 않았어요. Cloudflare CNAME 2개를 확인하고 다시 실행하세요.' >&2; exit 1; }

  echo '[2/5] 비공개 S3 버킷'
  if ! aws s3api head-bucket --bucket "$bucket" >/dev/null 2>&1; then
    aws s3api create-bucket --bucket "$bucket" --region $region \
      --create-bucket-configuration LocationConstraint=$region >/dev/null
  fi
  aws s3api put-bucket-tagging --bucket "$bucket" --tagging "{\"TagSet\":$tagjson}"
  aws s3api put-public-access-block --bucket "$bucket" --public-access-block-configuration \
    BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
  echo '[3/5] CloudFront 접근 권한과 주소 규칙'
  oac="$(aws cloudfront list-origin-access-controls --query "OriginAccessControlList.Items[?Name=='$name'].Id | [0]" --output text)"
  if none "$oac"; then
    oac="$(aws cloudfront create-origin-access-control --origin-access-control-config \
      "Name=$name,SigningProtocol=sigv4,SigningBehavior=always,OriginAccessControlOriginType=s3" --query OriginAccessControl.Id --output text)"
  fi
  fconf='Comment=map-mory.com landing routes,Runtime=cloudfront-js-2.0'
  if etag="$(aws cloudfront describe-function --name $name --stage DEVELOPMENT --query ETag --output text 2>/dev/null)"; then
    etag="$(aws cloudfront update-function --name $name --if-match "$etag" --function-config "$fconf" --function-code fileb://viewer-request.js --query ETag --output text)"
  else
    etag="$(aws cloudfront create-function --name $name --function-config "$fconf" --function-code fileb://viewer-request.js --query ETag --output text)"
  fi
  fn="$(aws cloudfront publish-function --name $name --if-match "$etag" --query FunctionSummary.FunctionMetadata.FunctionARN --output text)"

  echo '[4/5] CloudFront 배포'
  id="$(aws cloudfront list-distributions --query "DistributionList.Items[?Comment=='Mapmory production landing'].Id | [0]" --output text)"
  if none "$id"; then
    cat > /tmp/mapmory-dist.json <<EOF
{"DistributionConfig":{
 "CallerReference":"$name-$(date +%s)","Comment":"Mapmory production landing","Enabled":true,
 "Aliases":{"Quantity":2,"Items":["map-mory.com","www.map-mory.com"]},
 "DefaultRootObject":"index.html","HttpVersion":"http2and3","IsIPV6Enabled":true,"PriceClass":"PriceClass_200",
 "Origins":{"Quantity":1,"Items":[{"Id":"landing-s3","DomainName":"$bucket.s3.$region.amazonaws.com",
   "OriginAccessControlId":"$oac","S3OriginConfig":{"OriginAccessIdentity":""}}]},
 "DefaultCacheBehavior":{"TargetOriginId":"landing-s3","ViewerProtocolPolicy":"redirect-to-https","Compress":true,
   "AllowedMethods":{"Quantity":2,"Items":["GET","HEAD"],"CachedMethods":{"Quantity":2,"Items":["GET","HEAD"]}},
   "CachePolicyId":"658327ea-f89d-4fab-a63d-7e88639e58f6",
   "FunctionAssociations":{"Quantity":1,"Items":[{"FunctionARN":"$fn","EventType":"viewer-request"}]}},
 "ViewerCertificate":{"ACMCertificateArn":"$arn","SSLSupportMethod":"sni-only","MinimumProtocolVersion":"TLSv1.2_2021"}
},"Tags":{"Items":$tagjson}}
EOF
    id="$(aws cloudfront create-distribution-with-tags --distribution-config-with-tags file:///tmp/mapmory-dist.json --query Distribution.Id --output text)"
  fi
  # 이 배포만 버킷을 읽을 수 있다. ListBucket이 있어야 없는 주소가 403이 아니라 404로 나온다.
  cat > /tmp/mapmory-policy.json <<EOF
{"Version":"2012-10-17","Statement":[{"Sid":"LandingCloudFront","Effect":"Allow",
 "Principal":{"Service":"cloudfront.amazonaws.com"},"Action":["s3:GetObject","s3:ListBucket"],
 "Resource":["arn:aws:s3:::$bucket","arn:aws:s3:::$bucket/*"],
 "Condition":{"StringEquals":{"AWS:SourceArn":"arn:aws:cloudfront::$acct:distribution/$id"}}}]}
EOF
  aws s3api put-bucket-policy --bucket "$bucket" --policy file:///tmp/mapmory-policy.json
  echo '[5/5] 전 세계 배포 기다리기 (5~15분)'
  aws cloudfront wait distribution-deployed --id "$id"
  domain="$(aws cloudfront get-distribution --id "$id" --query Distribution.DomainName --output text)"
  echo; echo "완료. 배포 ID: $id / 버킷: $bucket"
  echo "다음: bash pipeline.sh. 첫 실행이 끝나고 https://$domain/release.txt 가 나오면"
  echo "Cloudflare에서 map-mory.com을 CNAME -> $domain 으로 바꾼다 (DNS only)."
  ;;
*) echo '사용법: bash setup.sh cert | deploy' >&2; exit 2 ;;
esac
