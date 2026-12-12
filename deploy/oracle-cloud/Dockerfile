# CargoSetu backend image for the Oracle Cloud test server.
# Works on both ARM (Ampere A1) and x86 machines.
# Built by docker-compose.yml in this folder (build context = repository root).

# ---------- Stage 1: build the jar ----------
FROM gradle:8.7-jdk17 AS build
WORKDIR /app
COPY build.gradle settings.gradle ./
COPY gradle ./gradle
RUN gradle dependencies --no-daemon > /dev/null
COPY src ./src
RUN gradle clean bootJar -x test --no-daemon

# ---------- Stage 2: run ----------
# The Playwright image already contains Chromium and its system libraries,
# which PdfGenerator needs to turn HTML into PDF (quotations, invoices).
# Keep its version equal to the playwright dependency in build.gradle (1.49.0).
FROM mcr.microsoft.com/playwright/java:v1.49.0-noble
WORKDIR /app
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1 \
    TZ=Asia/Kolkata \
    JAVA_OPTS="-Xms256m -Xmx1g"
COPY --from=build /app/build/libs/*.jar app.jar
EXPOSE 31201
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar --spring.profiles.active=${SPRING_PROFILES_ACTIVE:-prod}"]
