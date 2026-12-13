# Local validation report — 13 December 2026

Release candidate: GeyserReversion 1.0.7, built with Temurin Java 21.0.9.
All checks ran locally on Windows over loopback; no GitHub Actions, GitLab
CI/CD or hosted runner was used.

## Reference components

| Component | Version | SHA-256 |
| --- | --- | --- |
| Geyser-BungeeCord | 2.12.2 build 1333, commit `52e8a8a` | `7d1a7cbd0e5a22f7705f956f1abbf191e1596a554ae5c2fc053281b9964074c8` |
| Geyser core (compile/test) | Maven snapshot `2.12.2-20261210.095439-8` (git properties: build 1333, commit `52e8a8a`) | — |
| Floodgate (BungeeCord) | 2.2.5 build 141 | `ba79b19048e1255201ed886af5b437038d428e6e673d9756a8704235473c1544` |
| Proxy | FlameCord 2.7.2 (Waterfall 26.1) | `6416e874cf2d416fbb70d27647faca6e90a2e55deed2802fa880940464166e60` |
| Backend | Paper 26.3 build 277 (BungeeCord forwarding) | `7b1ede07ecd07adea3b6fa1f6438a4e05c9ad7884306f9f91529e702be66c425` |
| Cloudburst Protocol | 3.0.0.Beta15-20261129.211426-8 | — |
| netty-transport-raknet | 2.0.0.CR6-20261203.181844-28 | — |
| Server JVM | Temurin 25.0.2 | — |

Geyser and Floodgate are the newest builds published on 13 December 2026;
their hashes match the official download API.

## Automated results

| Suite | Tests | Purpose |
| --- | ---: | --- |
| `BridgeMappingAuditTest` | 3 | Fail-closed item/block bridge invariants |
| `BridgePipelineTest` | 60 | Movement across both shading boundaries; native codecs |
| `CodecRegressionTest` | 127 | Helper isolation, catalog parity, lowest-shared bridge selection, chest round-trips |
| `GameplayTranslationTest` | 416 | Inventories, typed recipe lists, player list, scoreboard, held items, movement, item use |
| `GeyserInternalCompatibilityTest` | 10 | Lifecycle, session hook transform of the real b1333 class (JVM-verified), class provider, internal surface, catalog, config |
| `LegacyJoinSequenceTest` | 56 | StartGame / ItemComponent / CreativeContent with 600 custom items, 160 custom blocks and a custom skull, through the full translation and wire chain, for every legacy protocol |
| `RuntimeDictionaryTest` | 3 | Per-session item dictionaries and block runtime ordering |

Unit run: 675 passed, 0 failed; the two opt-in network suites are skipped
unless a local target is given. Netty paranoid leak detection was enabled.

## Live loopback joins

Stack: FlameCord + Geyser-BungeeCord b1333 (`transport: both`, RakNet UDP
19140, NetherNet UDP 19141, `auth-type: floodgate`,
`validate-bedrock-login: false`) + Floodgate b141 + Paper 26.3-277, with
1,500 additional custom item mappings (1,501 custom items, 7 custom blocks,
199 custom block overrides registered by Geyser).

`LocalBedrockJoinTest` connected one throw-away, self-signed identity per
protocol. Each client completed RakNet, network settings (554+), encryption,
resource packs, StartGame, item registry, creative content, chunks and
PLAYER_SPAWN, sent movement, stayed connected, and decoded every packet it
received without error.

- **61 / 61 protocols passed**: all 56 legacy protocols (361 through 1001)
  through translation, and the 5 native protocols 2168, 2169, 2193, 2225 and
  2259.
- Each legacy session received 4,000–6,500 packets; the proxy logged 56
  translated joins and the backend accepted every player.
- The proxy log contained no warning, error, exception or translation-failure
  diagnostic during the run.
- With `transport: nethernet` the extension loaded, selected bridge 2168 and
  logged the RakNet requirement instead of failing.

The run first exposed five defects, all fixed in 1.0.7 and covered by tests:
the class provider could not resolve JDK classes for frame computation (session
hook not installed), wire registries left on Geyser's bridge definitions
(`Definition is not registered` on entity metadata), an unrequested
NetworkSettings packet and a prefixed compression codec for pre-1.19.30
logins, and the Ouranos 776 off-by-one that removed vanilla items.

## Startup diagnostics on Geyser 2.12.2-b1333

```
[geyser-reversion] Verified 3484 vanilla bridge item runtime IDs against Geyser mappings.
[geyser-reversion] Verified 17698 bridge block runtime states against Geyser mappings.
[geyser-reversion] Using Bedrock bridge codec 1.26.44 (2168) for translated clients.
[geyser-reversion] Accepting RakNet protocol versions [10, 11] for translated clients older than Bedrock 1.19.30.
```

## Release artifacts

| File | SHA-256 |
| --- | --- |
| `GeyserReversion-1.0.7.jar` | `55fed8d81fdfca5d0a46b1f39dc25b595b4e7f514afa3b99c76b209a4d0b1871` |
| `GeyserReversion-1.0.7-corresponding-source.zip` | `6611094b0514c49ec1a4b275b246f41dd694db89f8133bdd55e64a12ce170aba` |

Building `shadowJar` from the extracted source archive, without a `.git`
directory, reproduced the JAR bit for bit.

## Not covered

No official Bedrock client was used. Rendering, UI behavior, real-latency
movement reconciliation, anti-cheat interaction and backend switching remain
items for the real-client checklist in [COMPATIBILITY.md](COMPATIBILITY.md).
