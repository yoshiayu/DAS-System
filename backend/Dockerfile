FROM eclipse-temurin:21-jdk-jammy
ENV PLAYWRIGHT_BROWSERS_PATH=/opt/playwright-browsers
WORKDIR /app
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew
COPY src ./src
RUN ./gradlew bootJar installReportBrowser --no-daemon && apt-get update && apt-get install -y --no-install-recommends fonts-noto-cjk curl && rm -rf /var/lib/apt/lists/* && useradd --create-home --uid 10001 das
# Use the browser baked into the image when the non-root app renders reports.
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1
USER das
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "build/libs/das-0.1.0.jar"]
