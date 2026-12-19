import SwiftUI
import UIKit

@MainActor
final class MediaPermissionViewModel: ObservableObject {
    @Published private(set) var cameraStatus = MediaPermissionManager.cameraStatus()
    @Published private(set) var photoLibraryStatus = MediaPermissionManager.photoLibraryStatus()
    @Published private(set) var isRequestingCamera = false
    @Published private(set) var isRequestingPhotoLibrary = false

    func refresh() {
        cameraStatus = MediaPermissionManager.cameraStatus()
        photoLibraryStatus = MediaPermissionManager.photoLibraryStatus()
    }

    func requestCamera() async {
        guard cameraStatus == .notDetermined, !isRequestingCamera else { return }

        isRequestingCamera = true
        defer { isRequestingCamera = false }
        cameraStatus = await MediaPermissionManager.requestCameraAccess()
    }

    func requestPhotoLibrary() async {
        guard photoLibraryStatus == .notDetermined, !isRequestingPhotoLibrary else { return }

        isRequestingPhotoLibrary = true
        defer { isRequestingPhotoLibrary = false }
        photoLibraryStatus = await MediaPermissionManager.requestPhotoLibraryAccess()
    }
}

struct MediaPermissionView: View {
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var viewModel = MediaPermissionViewModel()

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("media_access_title")
                .font(.headline)

            permissionRow(
                title: String(localized: "media_camera"),
                status: viewModel.cameraStatus,
                isRequesting: viewModel.isRequestingCamera
            ) {
                handleCameraAction()
            }

            permissionRow(
                title: String(localized: "media_library"),
                status: viewModel.photoLibraryStatus,
                isRequesting: viewModel.isRequestingPhotoLibrary
            ) {
                handlePhotoLibraryAction()
            }

            if viewModel.photoLibraryStatus == .limited {
                Text("media_access_limited_message")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(20)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 20))
        .shadow(radius: 8)
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                viewModel.refresh()
            }
        }
    }

    private func permissionRow(
        title: String,
        status: MediaPermissionStatus,
        isRequesting: Bool,
        action: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.body.weight(.semibold))
                Text(status.description)
                    .font(.caption)
                    .foregroundStyle(status.tintColor)
            }

            Spacer()

            Button(status.actionTitle, action: action)
                .buttonStyle(.borderedProminent)
                .disabled(status == .authorized || status == .restricted || isRequesting)
        }
    }

    private func handleCameraAction() {
        if viewModel.cameraStatus == .notDetermined {
            Task { await viewModel.requestCamera() }
        } else {
            openSettings()
        }
    }

    private func handlePhotoLibraryAction() {
        if viewModel.photoLibraryStatus == .notDetermined {
            Task { await viewModel.requestPhotoLibrary() }
        } else {
            openSettings()
        }
    }

    private func openSettings() {
        guard let settingsURL = URL(string: UIApplication.openSettingsURLString) else {
            return
        }
        openURL(settingsURL)
    }
}

private extension MediaPermissionStatus {
    var description: String {
        switch self {
        case .notDetermined:
            return String(localized: "media_access_not_requested")
        case .authorized:
            return String(localized: "media_access_granted")
        case .limited:
            return String(localized: "media_access_limited")
        case .denied:
            return String(localized: "media_access_denied")
        case .restricted:
            return String(localized: "media_access_restricted_policy")
        }
    }

    var actionTitle: String {
        switch self {
        case .notDetermined:
            return String(localized: "media_access_request")
        case .authorized:
            return String(localized: "media_access_granted")
        case .limited, .denied:
            return String(localized: "settings_open")
        case .restricted:
            return String(localized: "media_access_restricted")
        }
    }

    var tintColor: Color {
        switch self {
        case .authorized:
            return .green
        case .limited:
            return .orange
        case .notDetermined:
            return .secondary
        case .denied, .restricted:
            return .red
        }
    }
}
