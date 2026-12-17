# ML Kit document scanner (receipt "Scan"): its components are found by reflection at runtime, and R8 full mode
# strips them, so GmsDocumentScanning.getClient() crashed in release builds only (NullPointerException in
# play-services-mlkit-document-scanner). Keep the library and the ML Kit common runtime it registers with.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_document_scanner.** { *; }
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
-keep class com.google.android.gms.common.moduleinstall.** { *; }

# Credential Manager finds its Play services provider by reflection: keep it, or Sign in with Google fails in release.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
