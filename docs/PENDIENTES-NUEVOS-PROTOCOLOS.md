# Pendientes — nuevos protocolos

Rama `feat/nuevos-protocolos` (head `8de4d5f`, 2026-12-09). Tras la integración, 13 de 15 puntos entraron. Esto es lo que quedó fuera o con límites, con el motivo y qué lo desbloquea. Sin merge a `main`.

## 1. AmneziaWG — no implementado

- **Motivo:** no hay artefacto Maven (`org.amnezia.awg:tunnel` devuelve 404) y la librería es dueña del TUN (GoBackend + JNI) mientras la app tiene un solo TUN propiedad de Xray; no encaja en el patrón puente-SOCKS. sing-box con AmneziaWG está descartado (upstream no lo soporta; solo forks de terceros).
- **Desbloqueo:** conseguir el artefacto AAR de AmneziaWG, o diseñar un segundo plano de datos VPN (segundo TUN). Es una decisión de arquitectura, no un parche.
- **Estado:** evaluado, no forzado.

## 2. ZIVPN / UDPX / UDP CUSTOM — no implementados a propósito

- ZIVPN por UDP es un túnel UDP basado en Hysteria; el modo UDP (Hysteria2) existente ya cubre lo verificado (ofuscación Salamander, contraseña, topes Mbps, port hopping por rangos).
- UDP CUSTOM es el mismo motor QUIC UDP de Hysteria (el panel lo lista con el mismo `udp-release.aar` que `udp_zivpn`).
- UDPX: no se encontró nada en ningún sitio.
- **Desbloqueo:** probar un servidor real ZIVPN / UDP-Custom contra el modo UDP (Hysteria2) existente; si algo no funciona ahí, documentar qué falta con capturas.

## 3. FastDNS — solo TCP

- El binario dnstt incluido solo escucha TCP; el `proto udp` de las capturas no es posible con ese binario. El poll se guarda pero no se aplica (dnstt no tiene flag).
- **Desbloqueo:** otro binario de túnel DNS que escuche UDP, o un dnstt con soporte UDP.

## 4. SlowDNS — motores y endurecimiento limitados

- Guardados en perfil y UI: motor (clásico / VayDNS / MasterDNS / SlipNet) y flags autoritativo / ruido / Stealth / Boost. El arranque los rechaza con error claro porque dnstt no tiene flags para ellos; no se ignoran en silencio.
- VayDNS es un fork de dnstt (`net2share/vaydns`, binarios `vaydns-*` propios, ClientIDs de 2 bytes): necesita otro binario empaquetado; sin NDK/SDK en la VM no se pudo verificar.
- MasterDNS existe como motor independiente sin internos verificados. SlipNet: DNS sobre TCP plano, fan-out / round-robin, sin repo ni especificación de cable verificados.
- **Desbloqueo:** leer el comportamiento de cada motor en el código de la app que los usa, o empaquetar el binario correspondiente y verificarlo contra un servidor real.

## 5. JTHCP — solo interruptor

- BHTTP está implementado como flag (framing de 29 bytes, modos 0–5, lanes BLN2/BOK2 verificados contra DragonCore). El comportamiento exacto de JTHCP dentro de BHTTP no aparece en el código abierto de DragonCore.
- **Desbloqueo:** verificar contra un servidor real con el modo activado y documentar qué bytes cambia.

## 6. NaiveProxy — sin importador `naive://` ni SNI personalizado

- Sin importador `naive://` (no hay estándar adoptado). Sin SNI personalizado (el CLI de naive no tiene flag).
- **Desbloqueo:** definir el formato de enlace propio, o esperar a que el CLI exponga SNI.

## 7. OpenVPN con proxy — falta el campo en la UI

- El motor ya existe (`OvpnProxy.java`, HTTP CONNECT + SOCKS5 con auth; `OvpnConfig` parsea `http-proxy` / `socks-proxy`). Si no se ve en la app, falta exponer los campos en el editor de perfil OpenVPN.
- **Desbloqueo:** añadir los campos en la UI del editor (host, puerto, usuario, contraseña, headers).

## 8. Build real y tests pendientes

- **Build real:** CI o entorno con Android SDK (en la VM no hay SDK).
- **Tests:** 101/104 en verde. Los 3 restantes (`bhttpV1`/`V2`, `hcr`) fallan solo con IPv4 `127.0.0.1` en la VM; los mismos 18 tests pasan 18/18 sobre `::1`. En un dispositivo real `127.0.0.1` es correcto y deben pasar.
- **Combinar / multi-hop general:** diseño pendiente (cómo se declaran los eslabones de una cadena, orden de arranque/parada, UI). Las combinaciones concretas (FastDNS, OpenVPN con SSH, SlowDNS + V2Ray) son el camino incremental hacia él.

## Lo que nunca se añade

SSR, Hysteria1, L2TP/IPsec, IKEv2, PPTP.
