# WorkManager persists the worker's class name in its database. Keep it stable across app updates.
-keep,allowoptimization class com.mapmory.android.UploadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
