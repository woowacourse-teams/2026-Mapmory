package com.mapmory.backend.region.application;

import com.mapmory.backend.region.domain.RegionNode;
import com.mapmory.backend.region.domain.RegionRepository;
import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 지역 계층(현재 496줄)을 메모리에 둔다. 지도 요약이 기록 수를 위 지역으로 올려 셀 때 쓴다.
 *
 * <p>처음 쓸 때 전부 읽는다. 지역은 배포 마이그레이션으로만 바뀌지만, 테스트는 앱이 뜬 뒤 지역을 넣으므로
 * 모르는 ID가 나오면 한 번 다시 읽는다. 다시 읽어도 없는 ID는 경고만 남기고 결과에서 뺀다.
 * 예전 지도 요약 쿼리가 region과 inner join해서 이런 기록을 뺐으므로 응답을 그대로 둔다.
 *
 * <p>맵은 불변이고 다시 읽을 때 통째로 바꿔 끼운다. 읽는 쪽은 잠그지 않고, 다시 읽기만 한 스레드씩 한다.
 */
@Component
public class RegionTree {

    private static final Logger log = LoggerFactory.getLogger(RegionTree.class);

    private final RegionRepository regionRepository;
    private volatile Map<Long, RegionNode> nodes;

    public RegionTree(RegionRepository regionRepository) {
        this.regionRepository = regionRepository;
    }

    /**
     * regionIds와 그 부모·국가를 모두 담은 계층을 준다. 다시 읽어도 없는 ID는 빠진다. 돌려준 맵은 바꿀 수 없다.
     */
    public Map<Long, RegionNode> covering(Collection<Long> regionIds) {
        Map<Long, RegionNode> current = nodes;
        if (current == null) {
            current = load(null);
        }
        if (current.keySet().containsAll(regionIds)) {
            return current;
        }
        Map<Long, RegionNode> reloaded = load(current);
        if (!reloaded.keySet().containsAll(regionIds)) {
            log.warn("지역 표를 다시 읽어도 없는 지역이라 지도 요약에서 뺍니다. regionIds={}", regionIds.stream()
                    .filter(regionId -> !reloaded.containsKey(regionId))
                    .toList());
        }
        return reloaded;
    }

    /**
     * seen은 부르는 쪽이 마지막으로 본 맵이다. 기다리는 동안 다른 스레드가 이미 새로 읽었으면 다시 읽지 않고 그것을 쓴다.
     */
    private synchronized Map<Long, RegionNode> load(Map<Long, RegionNode> seen) {
        Map<Long, RegionNode> current = nodes;
        if (current != seen) {
            return current;
        }
        Map<Long, RegionNode> loaded = regionRepository.findAllNodes().stream()
                .collect(Collectors.toUnmodifiableMap(RegionNode::id, Function.identity()));
        nodes = loaded;
        return loaded;
    }
}
