package com.mapmory.shared.presentation.group

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mapmory.shared.analytics.MapmoryAnalytics
import com.mapmory.shared.analytics.NoOpMapmoryAnalytics
import com.mapmory.shared.analytics.emit
import com.mapmory.shared.analytics.reportFailure
import com.mapmory.shared.data.remote.MapmoryApiException
import com.mapmory.shared.domain.group.GroupDetail
import com.mapmory.shared.domain.group.GroupInvitationPreview
import com.mapmory.shared.domain.group.GroupSummary as RemoteGroupSummary
import com.mapmory.shared.domain.group.IssuedGroupInvitation
import com.mapmory.shared.domain.repository.GroupRepository
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import mapmoryclient.shared.generated.resources.*
import org.jetbrains.compose.resources.StringResource

internal enum class LiveGroupSheet { CREATE, JOIN, INVITE, RENAME, LEAVE }

/** All actions use server responses. No sample group IDs, members or invitations enter this state. */
internal class LiveGroupState(
    private val repository: GroupRepository,
    private val analytics: MapmoryAnalytics = NoOpMapmoryAnalytics,
    private val issuedInvitations: MutableMap<Long, IssuedGroupInvitation> = mutableMapOf(),
    private val markNow: () -> TimeMark = { TimeSource.Monotonic.markNow() },
    private val onMembershipConfirmed: (Long) -> Unit = {},
) {
    var groups by mutableStateOf<List<RemoteGroupSummary>?>(null)
        private set
    var group by mutableStateOf<GroupDetail?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<StringResource?>(null)
        private set
    var sheet by mutableStateOf<LiveGroupSheet?>(null)
        private set
    var invitation by mutableStateOf<IssuedGroupInvitation?>(null)
        private set
    var preview by mutableStateOf<GroupInvitationPreview?>(null)
        private set
    var creationUncertain by mutableStateOf(false)
        private set
    var invitationToken by mutableStateOf<String?>(null)
        private set

    private data class NavigationSnapshot(
        val group: GroupDetail?, val sheet: LiveGroupSheet?,
        val invitation: IssuedGroupInvitation?, val preview: GroupInvitationPreview?, val error: StringResource?,
        val invitationToken: String?,
    )
    private var forward: NavigationSnapshot? = null
    private var listFetchedAt: TimeMark? = null
    private var loadedRecordRevision: Long? = null

    suspend fun loadIfNeeded(recordRevision: Long, force: Boolean = false) {
        if (busy) return
        if (force || groups == null || loadedRecordRevision != recordRevision ||
            listFetchedAt?.elapsedNow()?.let { it >= 1.minutes } != false) {
            load()
            if (error == null) loadedRecordRevision = recordRevision
        }
    }

    private var membershipRevision = 0L
    private val removedAtRevision = mutableMapOf<Long, Long>()

    fun clearForward() { forward = null }

    fun gestureBack(): Boolean {
        if (busy) return true
        if (sheet == null && group == null) return false
        val snapshot = NavigationSnapshot(group, sheet, invitation, preview, error, invitationToken)
        back()
        forward = snapshot
        return true
    }

    fun gestureForward(): Boolean {
        if (busy) return true
        val snapshot = forward ?: return false
        group = snapshot.group; sheet = snapshot.sheet
        invitation = snapshot.invitation; preview = snapshot.preview; error = snapshot.error
        invitationToken = snapshot.invitationToken
        forward = null
        return true
    }

    fun openSheet(value: LiveGroupSheet) {
        if (busy) return
        forward = null
        sheet = value
        error = null
        invitation = if (value == LiveGroupSheet.INVITE) issuedInvitations[group?.id] else null
        preview = null
        invitationToken = null
    }

    suspend fun openInvitation(token: String) {
        if (busy) return
        openSheet(LiveGroupSheet.JOIN)
        invitationToken = token
        checkInvitation(token)
    }

    fun dismissSheet() {
        if (busy) return
        sheet = null
        invitation = null
        preview = null
        invitationToken = null
        error = null
    }

    fun back(): Boolean {
        if (busy) return true
        clearForward()
        if (sheet != null) { dismissSheet(); return true }
        if (group != null) { group = null; error = null; return true }
        return false
    }

    fun resetPreview() { if (!busy) { preview = null; error = null } }

    fun removeGroup(id: Long) {
        issuedInvitations.remove(id)
        membershipRevision++
        removedAtRevision[id] = membershipRevision
        forward = null
        groups = groups?.filterNot { it.id == id }
        if (group?.id == id) {
            group = null
            sheet = null
            invitation = null
            preview = null
            invitationToken = null
            error = null
        }
    }

    suspend fun load() = perform {
        val started = TimeSource.Monotonic.markNow()
        val requestedRevision = membershipRevision
        val result = repository.groups()
        result.onSuccess { fresh ->
            // A departure during this read invalidates only that group's membership.
            // Discarding the whole response leaves a newly composed screen with no groups.
            val visible = fresh.filterNot { (removedAtRevision[it.id] ?: 0L) > requestedRevision }
            groups = visible
            listFetchedAt = markNow()
            group?.id?.takeIf { id -> visible.none { it.id == id } }?.let(::removeGroup)
        }.onFailure {
            error = message(it)
            analytics.reportFailure("group_list", it, mapOf("source" to "group_tab", "execution_mode" to "live"))
        }
        analytics.emit("group_list_loaded", mapOf(
            "source" to "group_tab", "execution_mode" to "live",
            "outcome" to if (result.isSuccess) "success" else "failure",
            "duration_ms" to started.elapsedNow().inWholeMilliseconds.toString(),
        ))
    }

    suspend fun openGroup(id: Long) = perform {
        repository.getGroup(id).onSuccess { group = it; onMembershipConfirmed(it.id) }.onFailure { error = message(it) }
    }

    suspend fun create(name: String) {
        if (creationUncertain) return
        perform {
            repository.createGroup(name.trim()).onSuccess {
                showGroup(it)
            }.onFailure {
                creationUncertain = it !is MapmoryApiException || it.statusCode >= 500
                error = if (creationUncertain) Res.string.group_create_uncertain else message(it)
            }
        }
    }

    suspend fun reviewCreationResult() = perform {
        repository.groups().onSuccess {
            groups = it
            group = null
            sheet = null
            creationUncertain = false
        }.onFailure { error = message(it) }
    }

    suspend fun rename(name: String) = perform {
        val current = group ?: return@perform
        repository.renameGroup(current.id, name.trim()).onSuccess(::showGroup).onFailure { error = message(it) }
    }

    suspend fun issueInvitation() = perform {
        val current = group ?: return@perform
        // Keep a successfully issued code visible instead of generating another on repeated taps.
        if (invitation != null) return@perform
        repository.createInvitation(current.id).onSuccess {
            issuedInvitations[current.id] = it
            invitation = it
        }.onFailure { error = message(it) }
    }

    suspend fun validateIssuedInvitation() = perform {
        val current = group ?: return@perform
        val issued = invitation ?: return@perform
        repository.previewInvitation(issued.token).onFailure {
            if (it is MapmoryApiException && it.statusCode == 404) {
                issuedInvitations.remove(current.id)
                invitation = null
            }
            error = message(it)
        }
    }

    suspend fun checkInvitation(code: String) = perform {
        preview = null
        repository.previewInvitation(code).onSuccess { preview = it }.onFailure { error = message(it) }
    }

    suspend fun acceptInvitation(code: String) = perform {
        if (preview == null) return@perform
        repository.acceptInvitation(code).onSuccess(::showGroup).onFailure { error = message(it) }
    }

    private fun showGroup(detail: GroupDetail) {
        onMembershipConfirmed(detail.id)
        group = detail
        listFetchedAt = null
        val existing = groups.orEmpty()
        val albumCount = existing.firstOrNull { it.id == detail.id }?.albumCount ?: 0
        val summary = RemoteGroupSummary(detail.id, detail.name, detail.members.size.toLong(), albumCount, existing.firstOrNull { it.id == detail.id }?.coverPhoto)
        groups = if (existing.any { it.id == detail.id }) existing.map { if (it.id == detail.id) summary else it }
            else existing + summary
        sheet = null
        invitation = null
        preview = null
        invitationToken = null
        creationUncertain = false
    }

    private suspend fun perform(block: suspend () -> Unit) {
        if (busy) return
        forward = null
        busy = true
        error = null
        try { block() } finally { busy = false }
    }

    private fun message(error: Throwable): StringResource = when ((error as? MapmoryApiException)?.code) {
        "INVALID_GROUP_NAME" -> Res.string.group_invalid_name
        "SOCIAL_LOGIN_REQUIRED" -> Res.string.group_social_sign_in_required
        "GROUP_NOT_FOUND" -> Res.string.group_not_found
        "INVITATION_NOT_FOUND" -> Res.string.group_invitation_code_missing
        "GROUP_FULL" -> Res.string.group_full_error
        "TOO_MANY_GROUPS" -> Res.string.group_too_many
        "INVITATION_RATE_LIMITED" -> Res.string.group_invitation_rate_limit
        else -> Res.string.group_request_error
    }
}
