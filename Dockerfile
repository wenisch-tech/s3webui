# syntax=docker/dockerfile:1.29

# CI passes the base image pinned to the digest it resolved, so the base.digest label is exact.
ARG BASE_IMAGE=cgr.dev/chainguard/jre:latest
FROM ${BASE_IMAGE}
WORKDIR /app

ARG BUILD_DATE
ARG BUILD_VERSION
ARG BUILD_REVISION
ARG BASE_DIGEST

# https://github.com/opencontainers/image-spec/blob/main/annotations.md
# Keep in step with the metadata list in .github/workflows/_docker.yml. Labels are public and
# unverified: no secrets, e-mail addresses or internal names. Origin is proven by the signature.
LABEL org.opencontainers.image.title="S3 Web UI" \
      org.opencontainers.image.description="Web interface for S3-compatible object storage: browse, upload, migrate and manage buckets, access policies and IAM." \
      org.opencontainers.image.url="https://wenisch.tech/solutions/s3webui/" \
      org.opencontainers.image.documentation="https://wenisch.tech/solutions/s3webui/docs/Installation/Docker/" \
      org.opencontainers.image.source="https://github.com/wenisch-tech/s3webui" \
      org.opencontainers.image.authors="Jean-Fabian Wenisch (https://wenisch.tech)" \
      org.opencontainers.image.vendor="wenisch.tech" \
      org.opencontainers.image.licenses="AGPL-3.0-only" \
      org.opencontainers.image.version="${BUILD_VERSION}" \
      org.opencontainers.image.revision="${BUILD_REVISION}" \
      org.opencontainers.image.created="${BUILD_DATE}" \
      org.opencontainers.image.base.name="cgr.dev/chainguard/jre:latest" \
      org.opencontainers.image.base.digest="${BASE_DIGEST}" \
      tech.wenisch.image.verify="https://wenisch.tech/solutions/s3webui/docs/Installation/Docker/#image-metadata-and-verification"

ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=20.0 -XX:+UseG1GC -Djava.security.egd=file:/dev/urandom"

# H2 database and the generated encryption key live here. Mount a volume on it, or the stored S3
# secrets are lost on every restart.
ENV APP_DATA_DIR=/app/data
VOLUME ["/app/data"]

COPY target/s3webui-*.jar /app/app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
