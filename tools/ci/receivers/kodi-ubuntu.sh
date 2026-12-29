#!/bin/bash
# Kodi from Ubuntu's own packages on a virtual screen; the workflow installs it. It uses Ubuntu's ffmpeg, not Kodi's own.
. "$(dirname "${BASH_SOURCE[0]}")/kodi-settings.sh"

start_receiver() {
    export DISPLAY=:99
    TOTUM_RECEIVER_VERSION="Kodi from Ubuntu, $(dpkg-query -W -f '${Package} ${Version}, ' kodi libavformat[0-9]*)"
    TOTUM_RECEIVER_SEES_US_AT=$(hostname -I | awk '{print $1}')
    export TOTUM_RECEIVER_VERSION TOTUM_RECEIVER_SEES_US_AT
    export TOTUM_KODI_RPC=http://127.0.0.1:8080/jsonrpc TOTUM_RECEIVER_DESCRIPTION="http://$TOTUM_RECEIVER_SEES_US_AT:1806/"
    mkdir -p ~/.kodi/userdata
    kodi_settings ~/.kodi/userdata
    Xvfb :99 -screen 0 1280x720x24 +extension GLX > "$TOTUM_RECEIVER_OUT/xvfb.log" 2>&1 &
    pulseaudio --start --exit-idle-time=-1
    export TOTUM_RECEIVER_EAR=pulse
    LIBGL_ALWAYS_SOFTWARE=1 kodi --standalone > "$TOTUM_RECEIVER_OUT/kodi-out.txt" 2>&1 &
    kodi_answers || { tail "$TOTUM_RECEIVER_OUT/kodi-out.txt"; return 1; }
}

stop_receiver() {
    cp ~/.kodi/temp/kodi.log "$TOTUM_RECEIVER_OUT/"
    pkill -f kodi.bin
    pkill Xvfb
}
