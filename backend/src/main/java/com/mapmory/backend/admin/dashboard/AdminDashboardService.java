package com.mapmory.backend.admin.dashboard;

import com.mapmory.backend.admin.dashboard.dto.AdminDashboardResponse.MemberStatistics;
import com.mapmory.backend.admin.dashboard.dto.AdminDashboardResponse.Period;
import com.mapmory.backend.admin.dashboard.dto.AdminDashboardResponse.PhotoStatistics;
import com.mapmory.backend.admin.dashboard.dto.AdminDashboardResponse.TravelRecordStatistics;
import com.mapmory.backend.admin.dashboard.dto.AdminDashboardResponse;
import com.mapmory.backend.common.exception.BusinessException;
import com.mapmory.backend.common.time.ServiceTime;
import com.mapmory.backend.member.api.AuthProvider;
import com.mapmory.backend.member.api.AdminMemberQuery;
import com.mapmory.backend.travelrecord.api.TravelRecordQuery;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminDashboardService {

    private static final int DEFAULT_PERIOD_DAYS = 7;

    private final AdminMemberQuery adminMemberQuery;
    private final TravelRecordQuery travelRecordQuery;
    private final Clock clock;

    public AdminDashboardService(
            AdminMemberQuery adminMemberQuery,
            TravelRecordQuery travelRecordQuery,
            Clock clock
    ) {
        this.adminMemberQuery = adminMemberQuery;
        this.travelRecordQuery = travelRecordQuery;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AdminDashboardResponse getDashboard(LocalDate requestedFrom, LocalDate requestedTo) {
        LocalDate today = ServiceTime.today(clock);
        LocalDate to = Objects.requireNonNullElse(requestedTo, today);
        LocalDate from = Objects.requireNonNullElse(requestedFrom, to.minusDays(DEFAULT_PERIOD_DAYS - 1));
        validateDateRange(from, to);

        LocalDateTime fromInclusive = ServiceTime.startOfDayInUtc(from);
        LocalDateTime toExclusive = ServiceTime.startOfDayInUtc(to.plusDays(1));
        return new AdminDashboardResponse(
                new Period(from, to),
                new MemberStatistics(
                        adminMemberQuery.countActive(),
                        adminMemberQuery.countActiveByProvider(AuthProvider.GUEST),
                        adminMemberQuery.countActiveByProvider(AuthProvider.KAKAO),
                        adminMemberQuery.countActiveByProvider(AuthProvider.GOOGLE),
                        adminMemberQuery.countActiveByProvider(AuthProvider.APPLE),
                        adminMemberQuery.countJoinedBetween(fromInclusive, toExclusive)
                ),
                new TravelRecordStatistics(
                        travelRecordQuery.countAll(),
                        travelRecordQuery.countCreatedBetween(fromInclusive, toExclusive)
                ),
                new PhotoStatistics(travelRecordQuery.countAllMedia())
        );
    }

    private void validateDateRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new BusinessException(AdminDashboardErrorCode.INVALID_DATE_RANGE);
        }
    }
}
