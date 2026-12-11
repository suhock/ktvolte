// Vendored, unmodified: https://github.com/Flyfish233/spake2-java tag 1.1.1 (GPL-3.0, see LICENSE).
// Kadb depends on it as com.github.Flyfish233:spake2-java:1.1.1, published only on JitPack.
plugins { `java-library` }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation("cafe.cryptography:ed25519-elisabeth:0.1.0")
    implementation("cafe.cryptography:curve25519-elisabeth:0.1.0")
    testImplementation("junit:junit:4.13.2")
}
