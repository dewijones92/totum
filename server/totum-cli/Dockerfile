# What changes least comes first, and the release comes last (ADR 267). PACKAGES_WEEK makes the system packages anew once a
# week, for their security updates: tools/pi/deploy-when-idle.sh gives the week, never the release.
FROM eclipse-temurin:21-jre AS base

ARG PACKAGES_WEEK=unset

RUN echo "system packages of week ${PACKAGES_WEEK}" \
 && apt-get update \
 && apt-get install -y --no-install-recommends curl ca-certificates nodejs npm \
 && rm -rf /var/lib/apt/lists/*

RUN (userdel --remove ubuntu 2>/dev/null || true) \
 && useradd --create-home --uid 1000 totum

ENV HOME=/home/totum \
    TOTUM_DATA=/home/totum/.totum

FROM base AS ai

ARG CLAUDE_CODE_VERSION=2.1.316

RUN apt-get update \
 && apt-get install -y --no-install-recommends jq \
 && rm -rf /var/lib/apt/lists/*

COPY --chmod=755 jq-sandbox.sh /usr/local/bin/jq

RUN npm install -g "@anthropic-ai/claude-code@${CLAUDE_CODE_VERSION}" \
 && npm cache clean --force

ARG TOTUM_VERSION
RUN --mount=type=bind,source=get-cli.sh,target=/tmp/get-cli.sh sh /tmp/get-cli.sh "$TOTUM_VERSION"

USER totum
ENV TOTUM_AI_MODEL=haiku
EXPOSE 8780
CMD ["/opt/totum/bin/totum", "ai-serve", "--port=8780"]

FROM base AS fetch

RUN apt-get update \
 && apt-get install -y --no-install-recommends ffmpeg python3 python3-venv mpv bluez pulseaudio-utils systemd adb patch \
 && rm -rf /var/lib/apt/lists/*

COPY requirements.txt /tmp/requirements.txt
COPY patches /opt/totum/patches

RUN python3 -m venv /opt/venv \
 && /opt/venv/bin/pip install --no-cache-dir -r /tmp/requirements.txt "yt-dlp[default]" \
 && sh /opt/totum/patches/apply.sh /opt/venv/bin/python \
 && chown -R totum:totum /opt/venv

COPY chromecast_helper.py /opt/totum/chromecast_helper.py
COPY airplay_helper.py /opt/totum/airplay_helper.py
COPY airplay_helper_test.py /opt/totum/airplay_helper_test.py

RUN CI=true PYTHONDONTWRITEBYTECODE=1 /opt/venv/bin/python /opt/totum/airplay_helper_test.py

ARG TOTUM_VERSION
RUN --mount=type=bind,source=get-cli.sh,target=/tmp/get-cli.sh sh /tmp/get-cli.sh "$TOTUM_VERSION"

USER totum
ENV TOTUM_PYTHON=/opt/venv/bin/python \
    TOTUM_JS_RUNTIME=node:/usr/bin/node \
    TOTUM_DOWNLOADS=/media/totum \
    TOTUM_LIBRARY_MOVIES=/media/videos/movies \
    TOTUM_LIBRARY_SERIES=/media/videos/series \
    TOTUM_AI_URL=http://ai-service:8780 \
    TOTUM_CAST_HELPER=/opt/totum/chromecast_helper.py \
    TOTUM_AIRPLAY_HELPER=/opt/totum/airplay_helper.py \
    TOTUM_CAST_PORT=8771 \
    PULSE_SERVER=unix:/run/pulse/native \
    PULSE_COOKIE=/run/pulse/cookie
EXPOSE 8770 8771 8772
CMD ["sh", "-c", "/opt/venv/bin/pip install -q -U 'yt-dlp[default]' || echo 'yt-dlp update failed; using the installed one'; exec /opt/totum/bin/totum serve --port=8770"]
