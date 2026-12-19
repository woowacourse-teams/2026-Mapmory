package com.mapmory.backend.statistics.web;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mapmory.backend.auth.token.jwt.JwtConfig;
import com.mapmory.backend.auth.token.jwt.JwtProvider;
import com.mapmory.backend.common.ProblemDetailFactory;
import com.mapmory.backend.member.Member;
import com.mapmory.backend.region.domain.RegionType;
import com.mapmory.backend.statistics.application.TopRegionStatistics;
import com.mapmory.backend.statistics.application.TravelStatistics;
import com.mapmory.backend.statistics.application.TravelStatisticsService;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TravelStatisticsController.class)
@Import({JwtConfig.class, JwtProvider.class, ProblemDetailFactory.class})
@DisplayName("여행 통계 API")
class TravelStatisticsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtProvider jwtProvider;

    @MockitoBean
    private EntityManager entityManager;

    @MockitoBean
    private TravelStatisticsService travelStatisticsService;

    private Long memberId;
    private Member member;

    @BeforeEach
    void setUpMember() {
        memberId = 10L;
        member = Member.of("통계 테스트 회원", UUID.randomUUID());
        // 서비스는 회원 ID만 받는다. 인증으로 얻은 회원의 ID가 그대로 넘어가는지 보려고 ID를 채운다.
        ReflectionTestUtils.setField(member, "id", memberId);
        when(entityManager.getReference(Member.class, memberId)).thenReturn(member);
    }

    @Test
    @DisplayName("현재 회원의 전체 여행 통계를 반환한다")
    void returnsTravelStatistics() throws Exception {
        when(travelStatisticsService.getStatistics(eq(memberId))).thenReturn(new TravelStatistics(
                24L,
                138L,
                3L,
                8L,
                List.of("JP", "KR", "US"),
                List.of(new TopRegionStatistics(
                        10L,
                        "11",
                        RegionType.PROVINCE,
                        "서울특별시",
                        7L
                ))
        ));

        mockMvc.perform(get("/api/v1/travel-records/statistics")
                        .header(HttpHeaders.AUTHORIZATION, bearer(memberId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recordCount").value(24))
                .andExpect(jsonPath("$.data.mediaCount").value(138))
                .andExpect(jsonPath("$.data.visitedCountryCount").value(3))
                .andExpect(jsonPath("$.data.visitedKoreaDistrictCount").value(8))
                .andExpect(jsonPath("$.data.visitedCountryCodes[0]").value("JP"))
                .andExpect(jsonPath("$.data.topRegions[0].regionId").value(10))
                .andExpect(jsonPath("$.data.topRegions[0].code").value("11"))
                .andExpect(jsonPath("$.data.topRegions[0].regionType").value("PROVINCE"))
                .andExpect(jsonPath("$.data.topRegions[0].name").value("서울특별시"))
                .andExpect(jsonPath("$.data.topRegions[0].recordCount").value(7));

        verify(travelStatisticsService).getStatistics(eq(memberId));
    }

    @Test
    @DisplayName("토큰 없이 요청하면 401을 반환한다")
    void rejectsUnauthenticatedRequest() throws Exception {
        mockMvc.perform(get("/api/v1/travel-records/statistics"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_ACCESS_TOKEN"));
    }

    private String bearer(Long id) {
        return "Bearer " + jwtProvider.issueAccessToken(id);
    }
}
