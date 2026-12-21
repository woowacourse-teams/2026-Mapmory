-- 일지 목록은 회원의 기록을 created_at 내림차순으로 한 페이지(20개)씩 읽는다.
-- 지금 인덱스(member_id, region_id)로는 회원의 기록을 모두 읽은 뒤 정렬한다(기록 1만인 회원에서 1만 행, 약 22ms. dev 2026-12-04).
-- 이 인덱스를 거꾸로 읽으면 정렬 없이 한 페이지만큼만 읽는다. 지역으로 거르는 목록과 지도 요약은 기존 인덱스를 계속 쓴다. (#789)
CREATE INDEX idx_record_member_created ON travel_record (member_id, created_at);
