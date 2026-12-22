# Aturan ProGuard / R8 untuk Amier Monitor.
# Kode Compose & AndroidX membawa consumer rules sendiri; file ini menjaga data & kelas yang dibutuhkan.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn org.robolectric.**
