package com.mapmory.shared.presentation.triprecord.screen

import androidx.compose.runtime.Composable
import com.mapmory.shared.domain.model.TagRules
import com.mapmory.shared.domain.model.TripRecordPhotoRules
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun localizedRecordMessage(message: String?): String? {
    val resource = when (message) {
        "여행 기록을 불러오지 못했습니다." -> Res.string.journal_error_load
        "장소를 검색하지 못했습니다." -> Res.string.map_place_search_failed
        "장소 정보를 불러오지 못했습니다." -> Res.string.map_place_failed
        "장소를 선택해 주세요." -> Res.string.flow_place_required
        "여행 장소를 선택해 주세요." -> Res.string.journal_error_destination_required
        "목록 갱신 실패" -> Res.string.journal_error_refresh
        "여행지별 기록을 불러오지 못했습니다." -> Res.string.journal_error_collection_load
        "지역 사진을 불러오지 못했습니다." -> Res.string.journal_error_region_photos_load
        "기록을 더 불러오지 못했습니다." -> Res.string.journal_error_more_entries
        "여행 기록을 삭제하지 못했습니다." -> Res.string.journal_error_delete
        "태그를 불러오지 못했습니다." -> Res.string.journal_error_tags_load
        "장소 검색을 지금 사용할 수 없어요. 잠시 후 다시 시도해 주세요." -> Res.string.journal_error_place_search_unavailable
        "태그를 저장하지 못했습니다." -> Res.string.journal_error_tag_save
        "여행 기록을 저장하지 못했습니다." -> Res.string.journal_error_save
        "이 장소가 있는 지역은 아직 앱에서 고를 수 없어요. 지역을 직접 검색해 선택해 주세요." -> Res.string.journal_error_place_area_unavailable
        "제주도 전체는 기록 지역으로 선택할 수 없어요. 제주시 또는 서귀포시를 검색해 주세요." -> Res.string.journal_error_jeju_scope
        "시작일을 입력해 주세요." -> Res.string.journal_error_start_date_required
        "올바른 시작일을 입력해 주세요." -> Res.string.journal_error_start_date_invalid
        "올바른 종료일을 입력해 주세요." -> Res.string.journal_error_end_date_invalid
        "종료일은 시작일보다 빠를 수 없습니다." -> Res.string.journal_error_date_order
        "입력한 내용을 확인해 주세요." -> Res.string.journal_error_fields_invalid
        TripRecordPhotoRules.RequiredMessage -> Res.string.journal_error_photo_required
        TripRecordPhotoRules.LimitMessage -> Res.string.journal_error_photo_limit
        TagRules.InvalidIdMessage -> Res.string.journal_error_tag_id
        TagRules.EmptyNameMessage -> Res.string.journal_error_tag_name_required
        TagRules.HashNotAllowedMessage -> Res.string.journal_error_tag_hash
        TagRules.NameTooLongMessage -> Res.string.journal_error_tag_name_length
        TagRules.UnnormalizedNameMessage -> Res.string.journal_error_tag_spaces
        TagRules.MemberLimitMessage -> Res.string.journal_error_tag_account_limit
        TagRules.DuplicateNameMessage -> Res.string.journal_error_tag_duplicate_name
        TagRules.RecordLimitMessage -> Res.string.journal_error_tag_entry_limit
        TagRules.DuplicateIdMessage -> Res.string.journal_error_tag_duplicate_id
        else -> null
    }
    return if (resource == null) message else stringResource(resource)
}
