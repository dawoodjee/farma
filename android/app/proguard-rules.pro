# Farma keeps release shrinking on; no reflection-heavy libraries are used.
-dontwarn org.jetbrains.annotations.**

# WorkManager instantiates the retry worker by reflection.
-keep class app.farma.android.sync.SyncWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
