package com.mapmory.shared.data.remote.model

import kotlinx.serialization.Serializable

@Serializable
data class ProblemDetailDto(
    val title: String? = null,
    val status: Int? = null,
    val detail: String? = null,
    val instance: String? = null,
    val code: String? = null,
    val errors: List<ProblemFieldErrorDto> = emptyList(),
)

@Serializable
data class ProblemFieldErrorDto(
    val field: String,
    val detail: String,
)

@Serializable
data class ApiResponseDto<T>(
    val data: T,
)

@Serializable
data class ServiceFeedbackRequestDto(
    val category: String,
    val content: String,
    val platform: String,
)

@Serializable
data class ShareVideoJobDto(
    val jobId: Long,
    val status: String,
)

@Serializable
data class CreateShareVideoRequestDto(
    val styleId: String,
    val pushTokenId: Long? = null,
)

@Serializable
data class PushTokenRequestDto(
    val token: String,
    val platform: String,
    val previousPushTokenId: Long? = null,
    val photoRecordCompletionEnabled: Boolean = true,
    val travelVideoCompletionEnabled: Boolean = true,
)

@Serializable
data class PushTokenRegistrationDto(
    val pushTokenId: Long,
)

@Serializable
data class PushTokenDeleteRequestDto(
    val pushTokenId: Long,
)

@Serializable
data class ShareVideoDownloadDto(
    val jobId: Long,
    val downloadUrl: String,
    val downloadUrlExpiresIn: Long,
)

@Serializable
data class GuestLoginResponseDto(
    val accessToken: String,
    val refreshToken: String,
    val isNewMember: Boolean,
)

@Serializable
data class RefreshTokenRequestDto(
    val refreshToken: String,
)

@Serializable
data class TokenResponseDto(
    val accessToken: String,
    val refreshToken: String,
)

@Serializable
data class PresignedUploadRequestDto(
    val files: List<UploadFileRequestDto>,
)

@Serializable
data class UploadFileRequestDto(
    val fileName: String,
    val contentType: String,
    val fileSize: Long,
)

@Serializable
data class PresignedUploadsDto(
    val uploads: List<PresignedUploadDto>,
)

@Serializable
data class PresignedUploadDto(
    val objectKey: String,
    val presignedUrl: String,
    val method: String,
    val contentType: String,
    val expiresIn: Long,
)

@Serializable
data class PageDto<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
    val hasNext: Boolean,
)

@Serializable
data class TagDto(
    val id: Long,
    val name: String,
)

@Serializable
data class TagRequestDto(
    val name: String,
)

@Serializable
data class TripRecordListItemDto(
    val id: Long,
    val photoCount: Int? = null,
    val title: String? = null,
    val regionName: String,
    val startDate: String,
    val endDate: String?,
    val thumbnailUrl: String? = null,
    val thumbnailUrlExpiresIn: Long? = null,
    val tags: List<TagDto> = emptyList(),
    val region: TripRecordRegionDto? = null,
)

@Serializable
data class RegionCodeDto(
    val code: String,
    val name: String,
)

@Serializable
data class TripRecordRegionDto(
    val country: RegionCodeDto,
    val province: RegionCodeDto? = null,
    val district: RegionCodeDto? = null,
)

@Serializable
data class TripRecordDetailDto(
    val id: Long,
    val title: String? = null,
    val content: String,
    val region: TripRecordRegionDto,
    val startDate: String,
    val endDate: String?,
    val objectKeys: List<String> = emptyList(),
    val media: List<TripRecordMediaDto> = emptyList(),
    val tags: List<TagDto> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
    val placeProvider: String? = null,
    val placeId: String? = null,
    val placeName: String? = null,
    val placeAttribution: String? = null,
    val placeAttributionUrl: String? = null,
)

@Serializable
data class PlaceCandidateDto(
    val placeId: String,
    val name: String,
    val address: String? = null,
    val attribution: String? = null,
    val attributionUrl: String? = null,
)

@Serializable
data class PlaceSelectionDto(
    val placeId: String,
    val name: String? = null,
    val countryCode: String? = null,
    val suggestedRegion: TripRecordRegionDto? = null,
    val manualRegionRequired: Boolean = false,
    val attribution: String? = null,
    val attributionUrl: String? = null,
)

@Serializable
data class PhotoLocationRequestDto(val latitude: Double, val longitude: Double)

@Serializable
data class PhotoRegionSuggestionDto(
    val countryCode: String? = null,
    val suggestedRegion: TripRecordRegionDto? = null,
    val manualRegionRequired: Boolean = false,
    val attribution: String? = null,
    val attributionUrl: String? = null,
)

@Serializable
data class TripRecordMediaDto(
    val id: Long,
    val objectKey: String,
    val viewUrl: String,
    val viewUrlExpiresIn: Long,
    val sortOrder: Int,
    val thumbnailUrl: String? = null,
    // 서버에 저장된 촬영일(yyyy-MM-dd). 예전 사진은 null이다.
    val capturedDate: String? = null,
)

@Serializable
data class TripRecordRequestDto(
    val countryCode: String,
    val provinceCode: String?,
    val districtCode: String?,
    val title: String,
    val content: String,
    val startDate: String,
    val endDate: String?,
    // v2 쓰기 API 본문이다. 배열 순서가 사진 순서다.
    val photos: List<TripRecordPhotoRequestDto> = emptyList(),
    val tagIds: List<Long> = emptyList(),
    val placeId: String? = null,
    val pushTokenId: Long? = null,
)

@Serializable
data class TripRecordPhotoRequestDto(
    val objectKey: String,
    // 촬영일(yyyy-MM-dd). 다른 기기와 그룹 멤버도 같은 날짜로 사진을 묶도록 서버에 남긴다. 모르면 null이다.
    val capturedDate: String? = null,
)

@Serializable
data class IdResponseDto(
    val id: Long,
)

@Serializable
data class MapRegionSummaryDto(
    val regionId: Long,
    val code: String,
    val regionType: String,
    val name: String,
    val count: Long,
    val level: String,
    val parentRegionId: Long? = null,
)

@Serializable
data class TripStatisticsDto(
    val recordCount: Long,
    val mediaCount: Long,
    val visitedCountryCount: Long,
    val visitedKoreaDistrictCount: Long,
    val visitedCountryCodes: List<String>,
    val topRegions: List<TopRegionStatisticsDto>,
)

@Serializable
data class TopRegionStatisticsDto(
    val regionId: Long,
    val code: String,
    val regionType: String,
    val name: String,
    val recordCount: Long,
)
