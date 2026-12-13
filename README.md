<p align="center">
  <img src="docs/images/brand/banner.png" alt="GeyserReversion: legacy Bedrock clients on modern Geyser" width="100%">
</p>

<h1 align="center">GeyserReversion</h1>

<p align="center">
  <b>Let every Bedrock version join your modern Geyser server.</b><br>
  A Geyser extension that translates Bedrock Edition 1.12 – 26.34 to the protocol Geyser speaks today.
</p>

<p align="center">
  <a href="#türkçe"><img alt="Türkçe" src="https://img.shields.io/badge/T%C3%BCrk%C3%A7e-Oku%20%E2%86%93-e30a17?style=for-the-badge"></a>
  <a href="https://gitlab.com/siberanka/GeyserReversion-AIRemake/-/releases/permalink/latest/downloads/plugin.jar"><img alt="Download" src="https://img.shields.io/badge/Download-Geyser%20Extension-f59e0b?style=for-the-badge&logo=gitlab&logoColor=white"></a>
</p>

<p align="center">
  <a href="https://gitlab.com/siberanka/GeyserReversion-AIRemake/-/releases"><img alt="Release" src="https://img.shields.io/gitlab/v/release/siberanka/GeyserReversion-AIRemake?sort=semver&label=release&color=22d3ee"></a>
  <a href="#requirements"><img alt="Geyser" src="https://img.shields.io/badge/Geyser-2.12.2%20(b1333)-0b7285"></a>
  <a href="#version-coverage"><img alt="Bedrock" src="https://img.shields.io/badge/Bedrock-1.12%20%E2%80%93%2026.70-2563eb"></a>
  <a href="#requirements"><img alt="Java" src="https://img.shields.io/badge/Java-21%2B-ea580c"></a>
  <a href="#license-and-credits"><img alt="License" src="https://img.shields.io/badge/license-GPL--3.0%20%2F%20AGPL--3.0-6b7280"></a>
  <a href="docs/VALIDATION-2026-12.md"><img alt="Live tests" src="https://img.shields.io/badge/live%20joins-61%2F61%20passed-22c55e"></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#configuration">Configuration</a> ·
  <a href="docs/COMPATIBILITY.md">Compatibility</a> ·
  <a href="docs/VALIDATION-2026-12.md">Validation report</a> ·
  <a href="https://gitlab.com/siberanka/GeyserReversion-AIRemake/-/issues">Issues</a>
</p>

---

## Overview

Geyser supports only the newest Bedrock releases. Players on an older phone,
console or launcher are turned away with "outdated client". **GeyserReversion**
sits inside Geyser as an extension and translates those older clients, packet by
packet, to a protocol Geyser understands. Players on current versions keep
using Geyser exactly as before.

> **Status:** 1.0.7, December 2026. Legacy support is **experimental**: it is
> covered by extensive automated and live loopback tests, but not certified with
> every real client, device and plugin combination. Read
> [Compatibility](docs/COMPATIBILITY.md) before production use.

## Features

- **56 legacy protocols, one jar** – Bedrock 1.12 through 26.34, translated in
  both directions through the [Ouranos](https://github.com/oryxel1/Ouranos)
  protocol engine.
- **Follows Geyser automatically** – the bridge is the oldest codec shared with
  the installed Geyser and moves up on its own when Geyser drops old versions.
  If no genuine shared codec exists, the extension disables itself safely.
- **Native clients untouched** – Bedrock 26.40 – 26.70 stay on Geyser's own
  login and codecs.
- **Built for large servers** – thousands of custom items and blocks, custom
  skulls, crafting recipes, creative inventory, player list and scoreboards are
  carried over.
- **Works where Geyser works** – Geyser Standalone, BungeeCord, Waterfall,
  FlameCord, Velocity and backend installs; online, offline and Floodgate
  authentication.
- **Version control for admins** – minimum version, blocked versions and custom
  kick messages.
- **Fail-safe by design** – unknown, preview and future protocols are rejected
  instead of guessed; a failed hook never stops the server.

## How it works

<p align="center">
  <img src="docs/images/architecture.png" alt="Legacy Bedrock client → RakNet → GeyserReversion → Geyser 2.12.2 → Java server" width="100%">
</p>

Legacy clients connect over RakNet. GeyserReversion takes over their login,
selects the client's own codec on the wire and translates every packet to and
from the bridge protocol (2168 / Bedrock 26.40 on Geyser 2.12.2). Geyser then
handles the session like any native player.

## Version coverage

<p align="center">
  <img src="docs/images/version-coverage.png" alt="Bedrock version coverage" width="100%">
</p>

| Client versions | Route | Status |
| --- | --- | --- |
| Bedrock 26.40 – 26.70 | Native Geyser 2.12.2 | Official Geyser support |
| Bedrock 26.0 – 26.34 | Translated → 2168 | Experimental, live-tested |
| Bedrock 1.16.100 – 1.21.132 | Translated → 2168 | Experimental, live-tested |
| Bedrock 1.12 – 1.16.40 | Translated → 2168 | Partially playable, not production-certified |
| Previews, betas, future versions | – | Rejected unless Geyser supports them natively |

The full protocol list and known limitations are in
[docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

## Requirements

| Component | Version |
| --- | --- |
| Geyser | **2.12.x** (reference: 2.12.2 build 1333). For Geyser 2.11 use release 1.0.6 |
| Floodgate (optional) | 2.2.5 build 141 |
| Java | 21 or newer |
| Platform | Anything Geyser runs on: Standalone, BungeeCord / Waterfall / FlameCord, Velocity, Paper / Spigot / Folia |

## Installation

1. Download the [latest release](https://gitlab.com/siberanka/GeyserReversion-AIRemake/-/releases)
   (`GeyserReversion-<version>.jar`).
2. Put the jar in Geyser's `extensions/` folder
   (for example `plugins/Geyser-BungeeCord/extensions/`).
3. Make sure Geyser listens on RakNet. In Geyser's `config.yml`:

   ```yaml
   bedrock:
     port: 19132
     webrtc-port: 19133   # NetherNet needs its own UDP port
     transport: both      # "nethernet" alone cannot accept legacy clients
   ```

4. Restart the server or proxy. The console shows:

   ```
   [geyser-reversion] Using Bedrock bridge codec 1.26.44 (2168) for translated clients.
   ```

> On a JVM with a Turkish or Azerbaijani locale, start the proxy with
> `-Duser.language=en -Duser.country=US`. Geyser 2.12.2 otherwise fails to read
> v2 custom item mapping files. This is a Geyser issue, independent of this
> extension.

## Configuration

`extensions/geyser-reversion/config.yml`:

| Key | Default | Description |
| --- | --- | --- |
| `debug-mode` | `false` | Log translation details for troubleshooting |
| `blocked-protocols` | `[]` | Protocol numbers that may not join (e.g. `[712]` blocks 1.21.20) |
| `min-protocol-id` | `-1` | Lowest protocol allowed; `-1` allows every supported version |
| `min-protocol-kick` | text | Kick message below the minimum; `%version%` is replaced |
| `version-not-supported-kick` | text | Kick message for versions this extension cannot translate |
| `block-protocol-kick` | text | Kick message for blocked protocols |

## Validation

<p align="center">
  <img src="docs/images/compatibility-card.png" alt="GeyserReversion 1.0.7 compatibility summary" width="420">
</p>

Every release is verified locally, without hosted CI:

- **675 automated tests** – codecs, translation round trips, recipes,
  inventories, movement, and a join sequence with 600 custom items and 160
  custom blocks for every legacy protocol.
- **61 / 61 live joins** through FlameCord + Geyser-BungeeCord 2.12.2-b1333 +
  Floodgate 2.2.5-b141 + Paper 26.3 with 1,501 custom items: each client logged
  in, spawned, moved and stayed connected.
- **Reproducible build** – the published source archive rebuilds the jar bit
  for bit.

Details and hashes: [docs/VALIDATION-2026-12.md](docs/VALIDATION-2026-12.md).

## Building from source

```powershell
git clone --recurse-submodules https://gitlab.com/siberanka/GeyserReversion-AIRemake.git
cd GeyserReversion-AIRemake
.\gradlew.bat clean test shadowJar sourceRelease --no-daemon
```

Requires Java 21. The build applies reviewed patches to an isolated copy of
Ouranos in `build/ouranos-src/` and never modifies the submodule. The jar is
written to `build/libs/`. The optional loopback join test runs against a local
Geyser started with `validate-bedrock-login: false`:
`.\gradlew.bat test --tests oxy.geyser.reversion.LocalBedrockJoinTest -PjoinPort=19132`.

## Support

Report problems on [GitLab issues](https://gitlab.com/siberanka/GeyserReversion-AIRemake/-/issues)
with the Geyser version, the client version and the console log. The
[GitHub repository](https://github.com/siberanka/GeyserReversion-AIRemake) is a
mirror.

## License and credits

GeyserReversion is licensed under **GPL-3.0**. The bundled Ouranos engine is
**AGPL-3.0**: if you run a modified build for players, you must offer them the
matching complete source. Every release includes a `corresponding-source` ZIP
for this.

Original work by **oxy / oryxel1**, **AnarchadiaMC**, **Blackjack200** and their
contributors; maintained by **siberanka**. Inspired by bundabrg/GeyserReversion,
with a different implementation. See [upstream attribution](UPSTREAM_ATTRIBUTION.md),
[third-party notices](THIRD_PARTY_NOTICES.md), the [GPL license](LICENSE) and the
[Ouranos license](Ouranos/LICENSE).

Minecraft is a trademark of Mojang Studios. Geyser is a project of GeyserMC.
This project is not affiliated with either.

---

## Türkçe

<p align="center">
  <a href="#overview"><img alt="English" src="https://img.shields.io/badge/English-Read%20%E2%86%91-1f6feb?style=for-the-badge"></a>
</p>

### GeyserReversion

**Her Bedrock sürümünü modern Geyser sunucunuza bağlayın.** GeyserReversion,
Bedrock Edition 1.12 – 26.34 istemcilerini Geyser'ın bugün konuştuğu protokole
çeviren bir Geyser eklentisidir (extension).

### Genel bakış

Geyser yalnızca en yeni Bedrock sürümlerini destekler. Eski telefon, konsol ya da
başlatıcı kullanan oyuncular "eski istemci" uyarısıyla geri çevrilir.
**GeyserReversion**, Geyser'ın içinde bir eklenti olarak çalışır ve bu eski
istemcileri paket paket Geyser'ın anladığı protokole çevirir. Güncel sürümdeki
oyuncular Geyser'ı eskisi gibi kullanmaya devam eder.

> **Durum:** 1.0.7, Aralık 2026. Eski sürüm desteği **deneyseldir**: kapsamlı
> otomatik ve canlı yerel testlerle doğrulanmıştır, ancak her gerçek istemci,
> cihaz ve eklenti birleşimiyle onaylanmış değildir. Canlı kullanımdan önce
> [Uyumluluk](docs/COMPATIBILITY.md) belgesini okuyun.

### Özellikler

- **Tek jar, 56 eski protokol** – Bedrock 1.12'den 26.34'e kadar, iki yönde de
  [Ouranos](https://github.com/oryxel1/Ouranos) protokol motoruyla çevrilir.
- **Geyser'ı kendiliğinden izler** – köprü, kurulu Geyser ile paylaşılan en eski
  codec'tir; Geyser eski sürümleri bıraktıkça kendiliğinden yukarı taşınır.
  Gerçek bir ortak codec yoksa eklenti kendini güvenle devre dışı bırakır.
- **Yerel istemcilere dokunmaz** – Bedrock 26.40 – 26.70, Geyser'ın kendi giriş
  akışını ve codec'lerini kullanır.
- **Büyük sunucular için** – binlerce özel eşya ve blok, özel kafalar, tarifler,
  yaratıcı envanter, oyuncu listesi ve skor tabloları aktarılır.
- **Geyser'ın çalıştığı her yerde** – Geyser Standalone, BungeeCord, Waterfall,
  FlameCord, Velocity ve sunucu içi kurulumlar; online, offline ve Floodgate
  kimlik doğrulaması.
- **Yöneticiler için sürüm kontrolü** – en düşük sürüm, engellenen sürümler ve
  özel atılma mesajları.
- **Güvenli tasarım** – bilinmeyen, önizleme ve gelecekteki protokoller tahmin
  edilmez, reddedilir; başarısız bir kanca sunucuyu asla durdurmaz.

### Nasıl çalışır

Eski istemciler RakNet üzerinden bağlanır. GeyserReversion girişlerini üstlenir,
hatta istemcinin kendi codec'ini seçer ve her paketi köprü protokolüne
(Geyser 2.12.2'de 2168 / Bedrock 26.40) ve geri çevirir. Ardından Geyser oturumu
yerel bir oyuncu gibi yönetir.

### Sürüm kapsamı

| İstemci sürümleri | Yol | Durum |
| --- | --- | --- |
| Bedrock 26.40 – 26.70 | Yerel Geyser 2.12.2 | Resmî Geyser desteği |
| Bedrock 26.0 – 26.34 | Çeviri → 2168 | Deneysel, canlı test edildi |
| Bedrock 1.16.100 – 1.21.132 | Çeviri → 2168 | Deneysel, canlı test edildi |
| Bedrock 1.12 – 1.16.40 | Çeviri → 2168 | Kısmen oynanabilir, canlı kullanım için onaylı değil |
| Önizleme, beta, gelecek sürümler | – | Geyser yerel desteklemiyorsa reddedilir |

Tam protokol listesi ve bilinen sınırlar: [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

### Gereksinimler

| Bileşen | Sürüm |
| --- | --- |
| Geyser | **2.12.x** (referans: 2.12.2 build 1333). Geyser 2.11 için 1.0.6 sürümünü kullanın |
| Floodgate (isteğe bağlı) | 2.2.5 build 141 |
| Java | 21 veya üzeri |
| Platform | Geyser'ın çalıştığı her yer: Standalone, BungeeCord / Waterfall / FlameCord, Velocity, Paper / Spigot / Folia |

### Kurulum

1. [Son sürümü](https://gitlab.com/siberanka/GeyserReversion-AIRemake/-/releases)
   indirin (`GeyserReversion-<sürüm>.jar`).
2. Jar dosyasını Geyser'ın `extensions/` klasörüne koyun
   (örneğin `plugins/Geyser-BungeeCord/extensions/`).
3. Geyser'ın RakNet dinlediğinden emin olun. Geyser `config.yml`:

   ```yaml
   bedrock:
     port: 19132
     webrtc-port: 19133   # NetherNet için ayrı bir UDP portu gerekir
     transport: both      # yalnızca "nethernet" eski istemcileri kabul edemez
   ```

4. Sunucuyu veya proxy'yi yeniden başlatın. Konsolda şu satır görünür:

   ```
   [geyser-reversion] Using Bedrock bridge codec 1.26.44 (2168) for translated clients.
   ```

> JVM dili Türkçe veya Azerice ise proxy'yi `-Duser.language=en -Duser.country=US`
> ile başlatın. Aksi hâlde Geyser 2.12.2, v2 özel eşya eşleme dosyalarını
> okuyamaz. Bu Geyser kaynaklı bir sorundur ve eklentiden bağımsızdır.

### Yapılandırma

`extensions/geyser-reversion/config.yml`:

| Anahtar | Varsayılan | Açıklama |
| --- | --- | --- |
| `debug-mode` | `false` | Sorun giderme için çeviri ayrıntılarını günlüğe yazar |
| `blocked-protocols` | `[]` | Giremeyecek protokol numaraları (örn. `[712]` 1.21.20'yi engeller) |
| `min-protocol-id` | `-1` | İzin verilen en düşük protokol; `-1` desteklenen tüm sürümlere izin verir |
| `min-protocol-kick` | metin | En düşük sürümün altındakilere atılma mesajı; `%version%` değiştirilir |
| `version-not-supported-kick` | metin | Eklentinin çeviremediği sürümler için atılma mesajı |
| `block-protocol-kick` | metin | Engellenen protokoller için atılma mesajı |

### Doğrulama

Her sürüm, barındırılan CI kullanılmadan yerelde doğrulanır:

- **675 otomatik test** – codec'ler, çeviri gidiş-dönüşleri, tarifler,
  envanterler, hareket ve her eski protokol için 600 özel eşya ile 160 özel
  blokluk bir giriş dizisi.
- **61 / 61 canlı giriş** – FlameCord + Geyser-BungeeCord 2.12.2-b1333 +
  Floodgate 2.2.5-b141 + Paper 26.3 ve 1.501 özel eşya ile: her istemci giriş
  yaptı, doğdu, hareket etti ve bağlı kaldı.
- **Yeniden üretilebilir derleme** – yayımlanan kaynak arşivi jar'ı bit bit
  aynı üretir.

Ayrıntılar ve özetler: [docs/VALIDATION-2026-12.md](docs/VALIDATION-2026-12.md).

### Kaynaktan derleme

```powershell
git clone --recurse-submodules https://gitlab.com/siberanka/GeyserReversion-AIRemake.git
cd GeyserReversion-AIRemake
.\gradlew.bat clean test shadowJar sourceRelease --no-daemon
```

Java 21 gerekir. Derleme, incelenmiş yamaları `build/ouranos-src/` içindeki ayrı
bir Ouranos kopyasına uygular ve alt modülü hiç değiştirmez. Jar `build/libs/`
klasörüne yazılır.

### Destek

Sorunları Geyser sürümü, istemci sürümü ve konsol günlüğüyle birlikte
[GitLab issues](https://gitlab.com/siberanka/GeyserReversion-AIRemake/-/issues)
üzerinden bildirin. [GitHub deposu](https://github.com/siberanka/GeyserReversion-AIRemake)
bir yansıdır.

### Lisans ve emeği geçenler

GeyserReversion **GPL-3.0** ile lisanslanmıştır. İçindeki Ouranos motoru
**AGPL-3.0**'dır: oyunculara değiştirilmiş bir derleme sunuyorsanız, eşleşen
tam kaynak kodunu da onlara sunmanız gerekir. Her sürüm bunun için bir
`corresponding-source` ZIP dosyası içerir.

Özgün çalışma **oxy / oryxel1**, **AnarchadiaMC**, **Blackjack200** ve katkıda
bulunanlara aittir; bakımını **siberanka** yapar. bundabrg/GeyserReversion'dan
esinlenmiştir, uygulaması farklıdır. Bkz. [üst proje atfı](UPSTREAM_ATTRIBUTION.md),
[üçüncü taraf bildirimleri](THIRD_PARTY_NOTICES.md), [GPL lisansı](LICENSE) ve
[Ouranos lisansı](Ouranos/LICENSE).

Minecraft, Mojang Studios'un ticari markasıdır. Geyser, GeyserMC'nin bir
projesidir. Bu proje ikisiyle de bağlantılı değildir.
