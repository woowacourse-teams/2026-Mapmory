# WorkManager persists the worker's class name in its database. Keep it stable across app updates.
-keep,allowoptimization class com.mapmory.android.UploadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Kakao SDK looks up ClientErrorCause enum constants by name through reflection.
-keepclassmembers enum com.kakao.sdk.common.model.ClientErrorCause {
    public static final com.kakao.sdk.common.model.ClientErrorCause *;
}
