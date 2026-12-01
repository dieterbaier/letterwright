plugins {
    id("letterwright.java-module")
}

description = "Implementation of the use cases: implements the inbound ports and uses the outbound ones (ADR-002)."

dependencies {
    api(project(":usecases-in"))
    implementation(project(":usecases-out"))
    implementation(project(":domain-service"))
    // Only the API; the host's application brings the provider (Spring Boot: Logback).
    implementation(libs.slf4j.api)
    // Captures the warnings in the tests.
    testImplementation(libs.logback.classic)
}
