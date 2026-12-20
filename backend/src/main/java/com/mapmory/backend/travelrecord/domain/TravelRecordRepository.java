package com.mapmory.backend.travelrecord.domain;

import com.mapmory.backend.region.domain.Region;
import com.mapmory.backend.tag.Tag;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TravelRecordRepository extends JpaRepository<TravelRecord, Long> {

    // 정리 직전에 다시 쓰이는 키를 찾는다.
    @Query("SELECT m.objectKey.value FROM RecordMedia m WHERE m.objectKey.value IN :keys")
    List<String> findObjectKeysIn(@Param("keys") Collection<String> keys);

    @Query("SELECT m.thumbKey FROM RecordMedia m WHERE m.thumbKey IN :keys")
    List<String> findThumbKeysIn(@Param("keys") Collection<String> keys);

    // 썸네일 워커(렌더러 서버)가 쓴다. thumb_key는 원본에서 만든 파생 데이터라 애그리거트 불변식과 무관해,
    // 루트를 거치지 않고 바로 읽고 채운다(ADR 0029). 빈 문자열도 썸네일 없음으로 본다(RecordMedia#getThumbnailObjectKey).
    @Query("""
        SELECT new com.mapmory.backend.travelrecord.domain.MediaWithoutThumbnail(m.id, m.objectKey.value)
        FROM RecordMedia m
        WHERE (m.thumbKey IS NULL OR m.thumbKey = '') AND m.id > :cursor
        ORDER BY m.id
        """)
    List<MediaWithoutThumbnail> findMediaWithoutThumbnail(@Param("cursor") Long cursor, Pageable pageable);

    // S3에 올라간 것을 확인한 키만 넣는다. 이미 값이 있으면 덮어쓰지 않는다.
    @Modifying
    @Transactional
    @Query("""
        UPDATE RecordMedia m SET m.thumbKey = :thumbKey
        WHERE m.id = :id AND (m.thumbKey IS NULL OR m.thumbKey = '')
        """)
    int attachThumbnail(@Param("id") Long id, @Param("thumbKey") String thumbKey);

    @Query("SELECT CASE WHEN COUNT(m) > 0 THEN TRUE ELSE FALSE END FROM RecordMedia m WHERE m.id = :id")
    boolean existsMediaById(@Param("id") Long id);

    @Query("""
        SELECT COUNT(m) FROM RecordMedia m
        WHERE (m.thumbKey IS NULL OR m.thumbKey = '') AND m.createdAt < :before
        """)
    long countMediaWithoutThumbnailCreatedBefore(@Param("before") LocalDateTime before);

    // 회원 데이터 파기가 지울 기록을 나눠 읽는다. 지운 뒤 다시 읽으므로 항상 처음부터 읽는다.
    @Query("SELECT r.id FROM TravelRecord r WHERE r.member.id = :memberId ORDER BY r.id")
    List<Long> findIdsByMemberId(@Param("memberId") Long memberId, Pageable pageable);

    @Query("SELECT m.objectKey.value FROM RecordMedia m WHERE m.travelRecord.id IN :ids")
    List<String> findObjectKeysByTravelRecordIdIn(@Param("ids") Collection<Long> ids);

    @Query("SELECT m.thumbKey FROM RecordMedia m WHERE m.travelRecord.id IN :ids AND m.thumbKey IS NOT NULL")
    List<String> findThumbKeysByTravelRecordIdIn(@Param("ids") Collection<Long> ids);

    // 회원 데이터 파기. 사진·태그 연결 행은 DB의 ON DELETE CASCADE가 지운다.
    @Modifying
    @Transactional
    @Query("DELETE FROM TravelRecord r WHERE r.id IN :ids")
    void deleteAllByIdIn(@Param("ids") Collection<Long> ids);

    /**
     * 상세 응답은 지역을 국가·시도·시군구로 펼쳐 보여주므로 Region의 parent·root까지 필요하다.
     * 둘 다 지연 로딩이고 open-in-view가 꺼져 있어, 여기서 함께 읽어두지 않으면
     * 웹 계층의 DTO 변환에서 LazyInitializationException이 난다.
     */
    @EntityGraph(attributePaths = {"region", "region.parent", "region.root"})
    Optional<TravelRecord> findByIdAndMemberId(Long id, Long memberId);

    /**
     * 기록을 바꾸는 흐름(수정·삭제)의 행 잠금. 같은 기록을 바꾸는 요청을 차례로 처리한다.
     *
     * <p>일지 행만 잠그려고 id만 읽는 네이티브 쿼리로 둔다. {@link #findByIdAndMemberId}에 잠금을 걸면
     * 함께 읽는 지역 행까지 FOR UPDATE로 잠겨, 같은 지역의 다른 회원 기록 수정까지 기다리게 된다.
     * 잠근 뒤 {@link #findByIdAndMemberId}로 읽는다. REPEATABLE READ의 스냅샷은 첫 일반 조회 때 생기므로,
     * 이 잠금을 트랜잭션의 첫 조회로 두어야 앞 요청이 커밋한 사진·태그를 본다.
     */
    @Query(value = "SELECT id FROM travel_record WHERE id = :id AND member_id = :memberId FOR UPDATE",
            nativeQuery = true)
    Optional<Long> lockByIdAndMemberId(@Param("id") Long id, @Param("memberId") Long memberId);

    /**
     * 다른 컨텍스트에 기록을 묶어 넘길 때 쓴다(TravelRecordQuery). 회원과 지역은 즉시 로딩이라
     * 함께 읽지 않으면 기록마다 조회가 한 번씩 더 나간다. 없는 id는 결과에서 빠진다.
     */
    @EntityGraph(attributePaths = {"member", "region"})
    List<TravelRecord> findAllByIdIn(Collection<Long> ids);

    /**
     * startDate가 같으면 TravelRecord.id 순서로 고정
     * region.root를 함께 조회해 지연 로딩 문제 방지
     * 개수 제한 없음
     */
    @EntityGraph(attributePaths = {"region", "region.root"})
    @Query("""
        SELECT travelRecord
        FROM TravelRecord travelRecord
        WHERE travelRecord.member.id = :memberId
        ORDER BY travelRecord.period.startDate ASC, travelRecord.id ASC
        """)
    List<TravelRecord> findAllForTravelTimeline(@Param("memberId") Long memberId);

    /**
     * RecordMedia는 TravelRecord 애그리거트 내부 엔티티이므로 루트 리포지토리에서 조회한다.
     * 다른 일지가 이미 쓰고 있는 Object Key인지 판별하는 데 쓴다.
     */
    @Query("""
        SELECT CASE WHEN COUNT(rm) > 0 THEN TRUE ELSE FALSE END
        FROM RecordMedia rm
        WHERE rm.objectKey.value IN :objectKeys
    """)
    boolean existsMediaByObjectKeyIn(@Param("objectKeys") Collection<String> objectKeys);

    /**
     * 키마다 붙어 있는 기록과 그 회원. 같은 사진 키 묶음으로 다시 온 저장인지 판정하는 데 쓴다(#783).
     * object_key가 유일하므로 키 하나에 행은 많아야 하나다.
     */
    @Query("""
        SELECT new com.mapmory.backend.travelrecord.domain.MediaOwner(rm.travelRecord.id, rm.travelRecord.member.id)
        FROM RecordMedia rm
        WHERE rm.objectKey.value IN :objectKeys
    """)
    List<MediaOwner> findMediaOwnersByObjectKeyIn(@Param("objectKeys") Collection<String> objectKeys);

    @Query("SELECT COUNT(rm) FROM RecordMedia rm WHERE rm.travelRecord.id = :travelRecordId")
    long countMediaByTravelRecordId(@Param("travelRecordId") Long travelRecordId);

    /**
     * 전체 사진이 필요한 조회용. 일지별 사진 순서를 고정한다.
     */
    @Query("""
        SELECT rm
        FROM RecordMedia rm
        WHERE rm.travelRecord.id IN :travelRecordIds
        ORDER BY rm.travelRecord.id ASC, rm.sortOrder ASC, rm.id ASC
    """)
    List<RecordMedia> findMediaByTravelRecordIdIn(
            @Param("travelRecordIds") Collection<Long> travelRecordIds
    );

    /** 목록용. 사진 엔티티 전체 대신 일지별 개수와 첫 사진의 키만 반환한다. */
    @Query(value = """
        SELECT
            counts.travel_record_id AS travelRecordId,
            counts.photo_count AS photoCount,
            first_media.object_key AS objectKey,
            first_media.thumb_key AS thumbKey
        FROM (
            SELECT travel_record_id, COUNT(*) AS photo_count
            FROM record_media
            WHERE travel_record_id IN (:travelRecordIds)
            GROUP BY travel_record_id
        ) counts
        JOIN record_media first_media
            ON first_media.id = (
                SELECT candidate.id
                FROM record_media candidate
                WHERE candidate.travel_record_id = counts.travel_record_id
                ORDER BY candidate.sort_order ASC, candidate.id ASC
                LIMIT 1
            )
        """, nativeQuery = true)
    List<TravelRecordListMediaSummary> findListMediaSummaries(
            @Param("travelRecordIds") Collection<Long> travelRecordIds
    );

    /**
     * TravelRecordTag도 애그리거트 내부 엔티티라 루트 리포지토리에서 조회한다. 상세 화면의 태그를 만든 순서로 읽는다.
     */
    @Query("""
        SELECT trt.tag
        FROM TravelRecordTag trt
        WHERE trt.travelRecord.id = :travelRecordId
        ORDER BY trt.tag.createdAt ASC, trt.tag.id ASC
    """)
    List<Tag> findTagsByTravelRecordId(@Param("travelRecordId") Long travelRecordId);

    /**
     * 목록 화면의 태그용. 한 페이지의 연결을 태그와 함께 한 번에 읽는다.
     */
    @Query("""
        SELECT trt
        FROM TravelRecordTag trt
        JOIN FETCH trt.tag
        WHERE trt.travelRecord.id IN :travelRecordIds
        ORDER BY trt.tag.createdAt ASC, trt.tag.id ASC
    """)
    List<TravelRecordTag> findTagLinksByTravelRecordIdIn(
            @Param("travelRecordIds") Collection<Long> travelRecordIds
    );

    /**
     * 목록 한 페이지. 목록 항목에 지역 이름을 쓰므로 지역을 함께 읽는다(JOIN FETCH). 함께 읽지 않으면 기록의 지역이
     * 기본 즉시 로딩이라 페이지 안 서로 다른 지역 수만큼 SQL이 더 나간다(기록 1만·지역 300인 회원 한 페이지에 20개).
     * 개수 쿼리는 FETCH를 쓸 수 없어 따로 적는다.
     */
    @Query(value = """
        SELECT tr
        FROM TravelRecord tr
        JOIN FETCH tr.region r
        WHERE tr.member.id = :memberId
          AND (:tagId IS NULL OR EXISTS (
              SELECT trt.id
              FROM TravelRecordTag trt
              WHERE trt.travelRecord.id = tr.id
                AND trt.tag.id = :tagId
          ))
    """, countQuery = """
        SELECT COUNT(tr)
        FROM TravelRecord tr
        WHERE tr.member.id = :memberId
          AND (:tagId IS NULL OR EXISTS (
              SELECT trt.id
              FROM TravelRecordTag trt
              WHERE trt.travelRecord.id = tr.id
                AND trt.tag.id = :tagId
          ))
    """)
    Page<TravelRecord> findByMemberIdAndOptionalTagId(
            @Param("memberId") Long memberId,
            @Param("tagId") Long tagId,
            Pageable pageable
    );

    /**
     * 지역 안의 기록을 찾는다. 국가는 그 아래 모든 지역, 시·도는 그 아래 시·군·구, 시·군·구는 자신만 포함한다.
     * 하위 지역의 parent는 바로 위 지역이고 root는 국가라서, 단위마다 조건 두 개로 찾도록 쿼리를 나눈다.
     * 지도 요약(RegionRollup)도 같은 포함 관계로 센다.
     * 페이지 쿼리는 전체 목록과 같은 이유로 지역을 함께 읽는다(JOIN FETCH, 개수 쿼리는 따로).
     */
    default Page<TravelRecord> findByMemberIdInRegion(Long memberId, Region region, Long tagId, Pageable pageable) {
        return switch (region.getRegionType()) {
            case COUNTRY -> findByMemberIdAndCountryIdAndOptionalTagId(memberId, region.getId(), tagId, pageable);
            case PROVINCE -> findByMemberIdAndProvinceIdAndOptionalTagId(memberId, region.getId(), tagId, pageable);
            case DISTRICT -> findByMemberIdAndRegionIdAndOptionalTagId(memberId, region.getId(), tagId, pageable);
        };
    }

    @Query(value = """
        SELECT tr
        FROM TravelRecord tr
        JOIN FETCH tr.region r
        WHERE tr.member.id = :memberId
          AND (
              r.id = :countryId
              OR r.root.id = :countryId
          )
          AND (:tagId IS NULL OR EXISTS (
              SELECT trt.id
              FROM TravelRecordTag trt
              WHERE trt.travelRecord.id = tr.id
                AND trt.tag.id = :tagId
          ))
    """, countQuery = """
        SELECT COUNT(tr)
        FROM TravelRecord tr
        WHERE tr.member.id = :memberId
          AND (
              tr.region.id = :countryId
              OR tr.region.root.id = :countryId
          )
          AND (:tagId IS NULL OR EXISTS (
              SELECT trt.id
              FROM TravelRecordTag trt
              WHERE trt.travelRecord.id = tr.id
                AND trt.tag.id = :tagId
          ))
    """)
    Page<TravelRecord> findByMemberIdAndCountryIdAndOptionalTagId(
            @Param("memberId") Long memberId,
            @Param("countryId") Long countryId,
            @Param("tagId") Long tagId,
            Pageable pageable
    );

    @Query(value = """
        SELECT tr
        FROM TravelRecord tr
        JOIN FETCH tr.region r
        WHERE tr.member.id = :memberId
          AND (
              r.id = :provinceId
              OR r.parent.id = :provinceId
          )
          AND (:tagId IS NULL OR EXISTS (
              SELECT trt.id
              FROM TravelRecordTag trt
              WHERE trt.travelRecord.id = tr.id
                AND trt.tag.id = :tagId
          ))
    """, countQuery = """
        SELECT COUNT(tr)
        FROM TravelRecord tr
        WHERE tr.member.id = :memberId
          AND (
              tr.region.id = :provinceId
              OR tr.region.parent.id = :provinceId
          )
          AND (:tagId IS NULL OR EXISTS (
              SELECT trt.id
              FROM TravelRecordTag trt
              WHERE trt.travelRecord.id = tr.id
                AND trt.tag.id = :tagId
          ))
    """)
    Page<TravelRecord> findByMemberIdAndProvinceIdAndOptionalTagId(
            @Param("memberId") Long memberId,
            @Param("provinceId") Long provinceId,
            @Param("tagId") Long tagId,
            Pageable pageable
    );

    @Query(value = """
        SELECT tr
        FROM TravelRecord tr
        JOIN FETCH tr.region r
        WHERE tr.member.id = :memberId
          AND r.id = :regionId
          AND (:tagId IS NULL OR EXISTS (
              SELECT trt.id
              FROM TravelRecordTag trt
              WHERE trt.travelRecord.id = tr.id
                AND trt.tag.id = :tagId
          ))
    """, countQuery = """
        SELECT COUNT(tr)
        FROM TravelRecord tr
        WHERE tr.member.id = :memberId
          AND tr.region.id = :regionId
          AND (:tagId IS NULL OR EXISTS (
              SELECT trt.id
              FROM TravelRecordTag trt
              WHERE trt.travelRecord.id = tr.id
                AND trt.tag.id = :tagId
          ))
    """)
    Page<TravelRecord> findByMemberIdAndRegionIdAndOptionalTagId(
            @Param("memberId") Long memberId,
            @Param("regionId") Long regionId,
            @Param("tagId") Long tagId,
            Pageable pageable
    );
}
