package com.mapmory.backend.region.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RegionRepository extends JpaRepository<Region, Long> {

    // parentId가 null이면 parent_id IS NULL로 조회하므로 국가도 이 메서드로 찾는다.
    @EntityGraph(attributePaths = {"parent", "root"})
    Optional<Region> findByParentIdAndRegionTypeAndRegionCode(
            Long parentId,
            RegionType regionType,
            String regionCode
    );

    boolean existsByRegionTypeAndRegionCode(RegionType regionType, String regionCode);

    // 주소로 찾은 지역을 트랜잭션 밖에서 응답으로 만들 때 국가와 시·도까지 읽는다.
    @EntityGraph(attributePaths = {"parent", "root"})
    List<Region> findByParentIdAndRegionType(Long parentId, RegionType regionType);

    // 지역 계층 전체를 값으로 읽는다. parent.id·root.id는 외래 키 열이라 조인하지 않아 국가(null)도 빠지지 않는다.
    @Query("""
            SELECT new com.mapmory.backend.region.domain.RegionNode(
                r.id, r.parent.id, r.root.id, r.regionCode, r.name, r.regionType)
            FROM Region r
            """)
    List<RegionNode> findAllNodes();
}
