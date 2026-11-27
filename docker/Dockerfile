# Base image
# No floating 'nuxeo:2027' alias exists yet (2023 and 2025 have one); '2027.x' tracks the
# latest 2027 build. Override with a concrete tag, e.g. --build-arg PLATFORM_VERSION=2027.0.246.
ARG PLATFORM_VERSION=2027.x
FROM docker-private.packages.nuxeo.com/nuxeo/nuxeo:${PLATFORM_VERSION}

# Build arguments
ARG BUILD_TAG=unknown
ARG SCM_REF=unknown
ARG VERSION=unknown
ARG PACKAGES_AUTH_USER
ARG PACKAGES_AUTH_TOKEN
ARG PLATFORM_VERSION

# Labels
LABEL org.nuxeo.ai.build-tag="$BUILD_TAG" \
      org.nuxeo.ai.scm-ref="$SCM_REF" \
      org.nuxeo.ai.version="$VERSION" \
      org.opencontainers.image.version="$VERSION" \
      org.opencontainers.image.revision="$SCM_REF" \
      org.opencontainers.image.source="git@github.com:nuxeo/nuxeo-ai.git" \
      org.opencontainers.image.title="Nuxeo AI Core" \
      org.opencontainers.image.description="Nuxeo AI Core based on Nuxeo Platform $PLATFORM_VERSION"

# Switch to root
USER root

# Combined system dependencies and secure private repo installation into a single RUN to reduce image layers
# --- Install system dependencies and secure private repo ---
# Ghostscript (AGPL, NXP-34098) and LibreOffice (shipped by the 2027 base image) are deliberately not installed.
# Keeps dnf until the base image drops it (NXP-34092), then switch to microdnf.
RUN --mount=type=secret,id=nuxeo-private,target=/tmp/nuxeo-private.repo \
    dnf -y install gettext && \
    envsubst </tmp/nuxeo-private.repo >/etc/yum.repos.d/nuxeo-private.repo && \
    dnf -y install --skip-broken \
        awscli \
        libwpd-tools \
        perl-Archive-Zip \
        perl-Image-ExifTool \
        poppler-utils \
        curl \
        unzip \
        zip \
        ffmpeg-nuxeo \
        ccextractor-nuxeo && \
    rm /etc/yum.repos.d/nuxeo-private.repo && \
    dnf clean all && \
    rm -rf /var/cache/dnf

USER nuxeo

RUN --mount=type=bind,target=/packages \
    --mount=type=secret,id=NUXEO_CLID,env=NUXEO_CLID \
    /install-packages.sh --clid ${NUXEO_CLID} nuxeo-web-ui replace-administrator-user-1.0.0 && \
    /install-packages.sh --offline \
    /packages/nuxeo-ai-core-${VERSION}.zip \
    /packages/nuxeo-ai-aws-package-${VERSION}.zip \
    /packages/nuxeo-ai-gcp-package-${VERSION}.zip \
    /packages/nuxeo-ai-image-quality-package-${VERSION}.zip \
    /packages/nuxeo-ai-content-intelligence-package-${VERSION}.zip
