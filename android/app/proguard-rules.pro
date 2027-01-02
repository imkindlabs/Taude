# JSch (the SSH connection to a cloud machine) finds its parts by their names. Ciphers and keys that only
# very old servers want stay out, and with them most of Bouncy Castle.
-keep class com.jcraft.jsch.* { *; }
-keep class com.jcraft.jsch.jce.* { *; }
-keep class com.jcraft.jsch.bc.XDH { *; }
-keep class com.jcraft.jsch.bc.SignatureEd25519 { *; }
-keep class com.jcraft.jsch.bc.KeyPairGenEdDSA { *; }
-keep class com.jcraft.jsch.bc.ChaCha20Poly1305 { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.apache.logging.**
-dontwarn org.slf4j.**
-dontwarn org.ietf.jgss.**
-dontwarn org.newsclub.**
-dontwarn com.sun.jna.**
# iroh is called through JNA, which finds classes, fields and methods by their names.
-keep class com.sun.jna.** { *; }
-keep class computer.iroh.** { *; }
-dontwarn java.awt.**
