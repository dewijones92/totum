#!/bin/bash
# kodi_settings <folder>: a Kodi that may be played to over DLNA, on known ports, and that says over JSON-RPC what it shows
kodi_settings() {
    cat > "$1/guisettings.xml" << 'XML'
<settings version="2">
  <setting id="services.upnp">true</setting>
  <setting id="services.upnprenderer">true</setting>
  <setting id="services.webserver">true</setting>
  <setting id="services.webserverport">8080</setting>
  <setting id="services.webserverauthentication">false</setting>
  <setting id="services.devicename">Living room Kodi</setting>
</settings>
XML
    echo '<advancedsettings version="1.0"><loglevel>1</loglevel></advancedsettings>' > "$1/advancedsettings.xml"
    echo '<upnpserver><UUID></UUID><Port>1805</Port><MaxReturnedItems>0</MaxReturnedItems><UUIDRenderer></UUIDRenderer>' \
        '<PortRenderer>1806</PortRenderer></upnpserver>' > "$1/upnpserver.xml"
}

kodi_answers() {
    curl -sSf --retry 90 --retry-delay 2 --retry-all-errors -m 5 -H 'Content-Type: application/json' \
        -d '{"jsonrpc":"2.0","id":1,"method":"JSONRPC.Ping"}' "$TOTUM_KODI_RPC" > /dev/null &&
        curl -sSf --retry 30 --retry-delay 1 --retry-all-errors -m 5 "$TOTUM_RECEIVER_DESCRIPTION" | grep -q MediaRenderer
}
