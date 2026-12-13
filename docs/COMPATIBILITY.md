# Bedrock compatibility — 13 December 2026

This is an experimental backward-compatibility extension, not a replacement
for Geyser's supported-version policy. A registered codec proves that a packet
format is available; it does **not** certify flawless client gameplay.

| Client versions | Route | Verification / support status |
| --- | --- | --- |
| Bedrock 26.40–26.70 | Native Geyser 2.12.2 build 1333 | Official current range; protocols 2168, 2169, 2193, 2225 and 2259 |
| Bedrock 26.0–26.34 | Ouranos, protocols 924 / 944 / 975 / 1001 → 2168 | Legacy translation; 1001 left Geyser in 2.12; experimental gameplay |
| Bedrock 1.21.110–1.21.132 | Ouranos, protocols 859 / 860 / 898 → 2168 | Wire, semantic and live loopback join coverage; experimental gameplay |
| Bedrock 1.16.100–1.21.100 | Ouranos, protocols 419–844 → 2168 | Wire, semantic and live loopback join coverage; experimental gameplay |
| Bedrock 1.12–1.16.40 | Ouranos, protocols 361 / 388 / 389 / 390 / 407 / 408 → 2168 | Upstream partially playable; not production-certified |
| Unregistered protocols, previews, beta clients and future releases | Rejected unless installed Geyser supports them natively | No guessed protocol or schema aliases |

The translation bridge is the **oldest** genuine codec shared by the installed
Geyser and the patched Ouranos catalog. On Geyser 2.12.2-b1333 that is
**2168 / 26.40**. The oldest shared codec is chosen because it is the closest
format to every legacy client. When a future Geyser drops 2168, the bridge
moves up to the next shared codec automatically; if no genuine shared codec
remains, the extension stays disabled and native clients are unaffected.
The bridge protocol itself is never translated as a client protocol: Geyser
serves those clients natively.

Legacy registered protocols (56):
361, 388, 389, 390, 407, 408, 419, 422, 428, 431, 440, 448, 465, 471, 475,
486, 503, 527, 534, 544, 545, 554, 557, 560, 567, 568, 575, 582, 589, 594,
618, 622, 630, 649, 662, 671, 685, 686, 712, 729, 748, 766, 776, 786, 800,
818, 819, 827, 844, 859, 860, 898, 924, 944, 975, 1001.

## Transport requirement (Geyser 2.12)

Geyser 2.12 replaced the RakNet-only transport. Every client older than
26.40 connects over **RakNet**, which Geyser 2.12 offers only with:

```yaml
bedrock:
  port: 19132
  webrtc-port: 19133   # NetherNet needs its own UDP port when transport is "both"
  transport: both
```

With `transport: nethernet` (the value an automatic config migration may
choose) Geyser opens no RakNet listener; the extension still loads and logs a
warning that legacy clients cannot connect. Clients older than 1.19.30 speak
RakNet protocol 10; the extension adds it to the RakNet listener only when such
protocols are enabled.

## What 1.0.7 changes

- **Geyser 2.12.2-b1333 support.** Bridge selection follows the oldest shared
  codec (2168) instead of failing with `No shared Bedrock bridge codec` after
  Geyser dropped protocol 1001. Ouranos gains the genuine 2168, 2169, 2193,
  2225 and 2259 codecs (Cloudburst Protocol Beta15).
- **New login integration.** Geyser 2.12 split login into a staged
  `LoginPacketHandler`. The extension now hooks the shared
  `GeyserServerInitializer#initSession` (used by both RakNet and NetherNet)
  through a member-free inline transform, installs its own login handler only
  for main-client sessions, and leaves native clients on Geyser's own handler.
  The copied GeyserMC handler and initializer classes were removed.
- **Large servers.** Internal translation helpers no longer apply network
  input limits (1,024 list entries) to registries written by Geyser itself.
  This is the cause of the `START_GAME / ITEM_COMPONENT / CREATIVE_CONTENT
  PacketSerializeException` seen with thousands of custom items and blocks:
  every legacy client before 1.21.60 failed at StartGame, newer ones at the
  item registry and creative inventory. Network-facing limits are unchanged.
- **Wire registries.** After StartGame the wire codec uses the client's item
  and block registries instead of Geyser's bridge registries. Previously,
  entity metadata holding a block (horses, minecarts, endermen…) closed the
  session with `Definition is not registered`.
- **Pre-1.19.30 login.** No unrequested NetworkSettings packet is sent, and
  the initial unprefixed compression is restored correctly.
- **1.21.60 (776) item registry.** Corrected an Ouranos off-by-one in the
  translator chain that applied the 776→766 conversion to 776 clients and left
  them without vanilla item definitions.
- **26.40 representation changes.** Typed recipe lists (shaped, shapeless,
  multi, chemistry, smithing…), per-entry player-list actions with trusted-skin
  flags, and scoreboard scorer types are converted in both directions. Before
  this, every legacy client lost all crafting recipes with a 26.40+ bridge.
- **Class transforms** no longer fail when stack-frame computation needs JDK
  classes (`java.lang.Throwable`), and a failed transform never stops the
  server: the extension stays disabled and logs why.
- `/geyser reload` re-runs bridge selection.

## Local evidence

The [December validation report](VALIDATION-2026-12.md) records exact builds,
hashes and results, including real loopback joins through FlameCord +
Geyser-BungeeCord 2.12.2-b1333 + Floodgate 2.2.5-b141 + Paper 26.3-277.

## Remaining limitations

Synthetic packets and an automated loopback client cannot prove what only a
real Bedrock client can: rendering, UI state, rubber-banding under latency,
crafting output consumption, inventory loss/duplication, anti-cheat
interaction and backend switches. No such end-to-end certification is claimed.

Old clients cannot represent every modern block, item, mob, UI container,
smithing template, trim or protocol feature. **Custom items reach legacy
clients as Ouranos polyfills** (a vanilla stand-in that carries the original
identifier and NBT and is restored on the way back); custom blocks unknown to
the client's palette are not rendered faithfully. Education-only material
reducers are not advertised. Pre-1.19.50 recipe tag/Molang descriptors cannot
be represented faithfully, so only affected recipes are omitted. Pre-1.20
smithing recipes are omitted.

The bridge is 26.40, not 26.70: translated clients do not gain every 26.70
feature. Native 26.40–26.70 clients continue to use Geyser's codecs and
mappings. Updating Geyser beyond the reference build requires repeating
validation.

Geyser 2.12.2 itself lower-cases custom-mapping enum names with the JVM
default locale. On a Turkish-locale JVM, v2 custom item mappings fail with
`unknown element in enum ItemDefinitionReaders`. Start the proxy with
`-Duser.language=en -Duser.country=US` if that applies; this is independent of
the extension.

Recommended production policy: keep native current clients, or enable only the
legacy protocols certified on a staging copy of the actual server. Use
`min-protocol-id` and `blocked-protocols`, and retain inventory/world backups.

## Real-client acceptance checklist

1. Test Floodgate and online authentication separately; reconnect and confirm
   that Floodgate/offline users never receive a Microsoft device-code prompt.
2. Walk, sprint, jump, swim, sneak, teleport, change dimensions and mount;
   check for rubber-banding and rejected movement.
3. Open chest variants, move/split/shift-transfer stacks both ways, reconnect,
   and check server-side inventory for loss, duplication or ghost items.
4. Craft shaped and shapeless recipes manually and through the recipe book;
   consume outputs and verify ingredient counts on the Java backend.
5. Test furnaces, brewing, creative inventory, hotbar swaps, placement,
   breaking, custom items and custom containers.
6. Repeat with latency/loss, mixed client versions, resource packs, anti-cheat
   and proxy backend switches while monitoring translation diagnostics.

Sources checked on 13 December 2026:
[official Geyser supported versions](https://geysermc.org/wiki/geyser/supported-versions/),
[Geyser build 1333 metadata](https://download.geysermc.org/v2/projects/geyser/versions/2.12.2/builds/1333),
[Floodgate build 141 metadata](https://download.geysermc.org/v2/projects/floodgate/versions/2.2.5/builds/141).
