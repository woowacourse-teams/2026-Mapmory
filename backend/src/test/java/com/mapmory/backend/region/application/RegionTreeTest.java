package com.mapmory.backend.region.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mapmory.backend.region.domain.RegionNode;
import com.mapmory.backend.region.domain.RegionRepository;
import com.mapmory.backend.region.domain.RegionType;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("메모리 지역 계층")
class RegionTreeTest {

    private static final RegionNode KOREA = new RegionNode(1L, null, null, "KR", "대한민국", RegionType.COUNTRY);
    private static final RegionNode SEOUL = new RegionNode(2L, 1L, 1L, "11", "서울특별시", RegionType.PROVINCE);
    private static final RegionNode JONGNO = new RegionNode(3L, 2L, 1L, "11110", "종로구", RegionType.DISTRICT);

    @Mock
    private RegionRepository regionRepository;

    @Test
    @DisplayName("처음 쓸 때 지역 표 전체를 한 번 읽고, 그 뒤에는 다시 읽지 않는다")
    void loadsOnceOnFirstUse() {
        when(regionRepository.findAllNodes()).thenReturn(List.of(KOREA, SEOUL, JONGNO));
        RegionTree tree = new RegionTree(regionRepository);

        tree.covering(Set.of(3L));
        assertThat(tree.covering(Set.of(1L, 2L)))
                .containsEntry(1L, KOREA)
                .containsEntry(2L, SEOUL)
                .containsEntry(3L, JONGNO);

        verify(regionRepository, times(1)).findAllNodes();
    }

    @Test
    @DisplayName("모르는 지역 ID가 나오면 지역 표를 한 번 다시 읽는다")
    void reloadsOnceForUnknownRegion() {
        when(regionRepository.findAllNodes())
                .thenReturn(List.of(KOREA, SEOUL))
                .thenReturn(List.of(KOREA, SEOUL, JONGNO));
        RegionTree tree = new RegionTree(regionRepository);
        tree.covering(Set.of(1L));

        assertThat(tree.covering(Set.of(3L))).containsEntry(3L, JONGNO);
        assertThat(tree.covering(Set.of(3L))).containsEntry(3L, JONGNO);

        verify(regionRepository, times(2)).findAllNodes();
    }

    @Test
    @DisplayName("다시 읽어도 없는 지역 ID는 예외 없이 결과에서 빠진다")
    void omitsRegionStillUnknownAfterReload() {
        // 예전 쿼리는 region과 inner join해서 이런 기록을 조용히 뺐다. 응답이 바뀌지 않게 같게 둔다.
        when(regionRepository.findAllNodes()).thenReturn(List.of(KOREA));
        RegionTree tree = new RegionTree(regionRepository);

        Map<Long, RegionNode> nodes = tree.covering(Set.of(1L, 99L));

        assertThat(nodes).containsEntry(1L, KOREA).doesNotContainKey(99L);
        verify(regionRepository, times(2)).findAllNodes();
    }

    @Test
    @DisplayName("돌려준 계층은 바꿀 수 없다")
    void returnsUnmodifiableMap() {
        when(regionRepository.findAllNodes()).thenReturn(List.of(KOREA));
        RegionTree tree = new RegionTree(regionRepository);

        Map<Long, RegionNode> nodes = tree.covering(Set.of(1L));

        assertThatThrownBy(() -> nodes.put(9L, KOREA))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
