File Manager (native Java, no Gradle, no AndroidX, no INTERNET permission)

Build:   export ANDROID_HOME=/path/to/sdk   (build-tools + a platform, JDK 11+)
         ./build.sh   ->  FileManager.apk (signed with a generated debug key)
Package: com.bainamigo.filemanager   minSdk 24   targetSdk 33
Layout:  AndroidManifest.xml, res/ (vector icons + launcher), src/com/bainamigo/filemanager/*.java
