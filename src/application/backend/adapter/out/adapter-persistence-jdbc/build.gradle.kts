plugins {
    id("letterwright.java-module")
}

description = "Outbound adapter: persistence with Spring JDBC and Liquibase (ADR-006). Knows only the outbound ports."

dependencies {
    implementation(project(":usecases-out"))
    implementation(libs.spring.jdbc)
    implementation(libs.spring.tx)
    // Sample data is stored as JSON text, portable across databases (#145).
    implementation(libs.jackson.databind)

    // The changelog is a resource; the host or the starter (#149) runs it. The tests run it themselves.
    testImplementation(libs.liquibase.core)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.mariadb)
    testRuntimeOnly(libs.postgresql)
    testRuntimeOnly(libs.mariadb.java.client)
}
