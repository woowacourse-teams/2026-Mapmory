package com.mapmory.backend.travelrecord.domain;

import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface OrphanedMediaRepository extends JpaRepository<OrphanedMedia, Long> {

    // 기록 삭제·수정과 같은 트랜잭션에서 적는다. 롤백되면 같이 사라져야 하므로 트랜잭션 없이는 부르지 못한다.
    // 큐에 있는 키는 다시 붙이지 못하지만(existsByObjectKeyIn), 그 확인을 지난 드문 경우에 같은 키가 또 올 수 있어 무시한다.
    @Modifying
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "INSERT IGNORE INTO orphaned_media (object_key) VALUES (:objectKey)", nativeQuery = true)
    void enqueue(@Param("objectKey") String objectKey);

    // 기록에 붙이려는 키가 지울 예정인지 본다. 정리 배치는 S3에서 지운 뒤에야 행을 없애므로, 지우는 동안에도 행이 남아 있다.
    boolean existsByObjectKeyIn(Collection<String> objectKeys);

    // 기록에 한 번도 붙지 않은 업로드를 넣는다(#186). 대조 배치가 나열과 DB 대조를 마친 뒤 이 쿼리 전에 기록에 붙을 수 있어,
    // 대조 결과를 믿지 않고 같은 문장에서 record_media를 다시 본다. 붙어 있으면 넣지 않고 0을 돌려준다.
    // REPEATABLE READ의 INSERT ... SELECT는 record_media를 잠그며 읽으므로, 저장 중인 트랜잭션이 같은 키를 넣었으면 그 커밋을 기다린 뒤 본다.
    // 넣은 뒤에 붙는 드문 경우는 정리 배치가 지우기 직전에 다시 확인해 지우지 않는다.
    @Modifying
    @Transactional
    @Query(value = """
            INSERT IGNORE INTO orphaned_media (object_key)
            SELECT :objectKey FROM DUAL
            WHERE NOT EXISTS (SELECT 1 FROM record_media WHERE object_key = :objectKey)
            """, nativeQuery = true)
    int enqueueIfUnattached(@Param("objectKey") String objectKey);

    @Query("SELECT m.objectKey FROM OrphanedMedia m WHERE m.objectKey IN :objectKeys")
    List<String> findObjectKeysIn(@Param("objectKeys") Collection<String> objectKeys);

    List<OrphanedMedia> findByIdGreaterThanOrderById(Long id, Pageable pageable);

    @Modifying
    @Transactional
    @Query("DELETE FROM OrphanedMedia m WHERE m.objectKey IN :objectKeys")
    void deleteAllByObjectKeyIn(@Param("objectKeys") Collection<String> objectKeys);
}
