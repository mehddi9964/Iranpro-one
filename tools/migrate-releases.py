#!/usr/bin/env python3
"""Copy only enumerated IranPro APK releases; verify hashes; never delete originals."""
import argparse, hashlib, json, pathlib, shutil, subprocess, tempfile, time
SOURCE = "mehddi9964/Print"
DEST = "mehddi9964/Iranpro-one"
MANIFEST = json.loads(r'''[
  {
    "tag": "iranpro-beta30",
    "title": "IranPro One Beta 30 ARM64",
    "notes": "Experimental Flutter dashboard with Rust native Earth projection and compute routines; classic dashboard fallback; Go VPN and Python relay remain unchanged; physical device test pending. Uses identical verified Beta 24 ARM64 native core and Relay 0.4. IP geolocation is approximate; handset validation pending. Source: af8e3e5b2a4005fbb98e18cd838a6b6a81906ba3.",
    "source": "af8e3e5b2a4005fbb98e18cd838a6b6a81906ba3",
    "assets": [
      {
        "name": "IranPro-One-Beta30-arm64-v8a.apk",
        "size": 42076583,
        "digest": "sha256:aefb7a83f6d5a2de2bb3306b227e1358386aad4238115d862bad83dc22c98359"
      },
      {
        "name": "IranPro-One-Beta30-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:4fa4ee1858702c684ad6e213915304aa8da7a73e26eb027429b36aeb79e587b6"
      }
    ]
  },
  {
    "tag": "iranpro-beta29",
    "title": "IranPro One Beta 29 ARM64",
    "notes": "Service-level VPN health checks continue outside the app; screen-aware cadence, no duplicate Activity ping, bounded underlying interface refresh after successive failures. Preserves native core and subscription logic. Uses identical verified Beta 24 ARM64 native core and Relay 0.4. IP geolocation is approximate; handset validation pending. Source: b237ce5111b49cbfddfb0d7498d5b8c6cc0f564e.",
    "source": "b237ce5111b49cbfddfb0d7498d5b8c6cc0f564e",
    "assets": [
      {
        "name": "IranPro-One-Beta29-arm64-v8a.apk",
        "size": 33115751,
        "digest": "sha256:9fa0fc8cf63ce96ac9dc1d34b478b029be5817014bd728031e224448bd03c0fa"
      },
      {
        "name": "IranPro-One-Beta29-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:9e1128838fe0c788f076d16b32a8f3688fb03037cade05bb7a8a31e6c8a1acb6"
      }
    ]
  },
  {
    "tag": "iranpro-beta28",
    "title": "IranPro One Beta 28 ARM64",
    "notes": "Animated destination flag pinned to verified VPN egress geolocation; preserves Beta 27 dashboard, live ping and subscription flow. Uses identical verified Beta 24 ARM64 native core and Relay 0.4. IP geolocation is approximate; handset validation pending. Source: 2457df6c17226ff7cda86f9e2bf071a4c130c02d.",
    "source": "2457df6c17226ff7cda86f9e2bf071a4c130c02d",
    "assets": [
      {
        "name": "IranPro-One-Beta28-arm64-v8a.apk",
        "size": 33115751,
        "digest": "sha256:2ce5acbfe989a99cf4790ef81e84e95248d904bae6750917243df084b9b39273"
      },
      {
        "name": "IranPro-One-Beta28-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:5476b063d2375b843300bbfe825e13176bf37e60c8b3996e0ab448ecac0ebcb5"
      }
    ]
  },
  {
    "tag": "iranpro-beta27",
    "title": "IranPro One Beta 27 ARM64",
    "notes": "Tehran solar day/night NASA globe, separate five-second VPN HTTPS latency on home, compact top quota with wordmark and five bottom tabs; no drawer. Uses identical verified Beta 24 ARM64 native core and Relay 0.4. IP geolocation is approximate; handset validation pending. Source: 4e990942f5967ffe5a3d01eb35b7fe118d010dda.",
    "source": "4e990942f5967ffe5a3d01eb35b7fe118d010dda",
    "assets": [
      {
        "name": "IranPro-One-Beta27-arm64-v8a.apk",
        "size": 33111655,
        "digest": "sha256:ce1c334033efa3befb1533f163afcfbc41d0d512f9f6782a01fe43462a5e07a0"
      },
      {
        "name": "IranPro-One-Beta27-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:cf06d306b96f183f289bed0ea7652944f7a7b642f2e2916a92bfa7dbec1bbc15"
      }
    ]
  },
  {
    "tag": "iranpro-beta26",
    "title": "IranPro One Beta 26 ARM64 TLS pilot",
    "notes": "Full-screen animated NASA globe, globe-only connection control, compact subscription card and account-based logs and account switching; four bottom tabs. Uses identical verified Beta 24 ARM64 native core and Relay 0.4. IP geolocation is approximate; handset validation pending. Source: df2415dc62671ebfe715e382f2524df58e4b6e4b.",
    "source": "df2415dc62671ebfe715e382f2524df58e4b6e4b",
    "assets": [
      {
        "name": "IranPro-One-Beta26-arm64-v8a.apk",
        "size": 33111655,
        "digest": "sha256:a1cec883da0eb0a4895b7871fddcfa3ebd708134f82328d40999aeab7699ae11"
      },
      {
        "name": "IranPro-One-Beta26-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:e27a3219b08dbfd42904dc776628228d15312809326124c2071b58fadf8663af"
      }
    ]
  },
  {
    "tag": "iranpro-beta25",
    "title": "IranPro One Beta 25 ARM64 TLS pilot",
    "notes": "Subscription check on connection and every 10 minutes, animated quota dashboard, VPN exit globe, dedicated logs and configs. Uses identical verified Beta 24 ARM64 native core and Relay 0.4. IP geolocation is approximate; handset validation pending. Source: e462a00929b3bf69236108f371f73f9ca51953a7.",
    "source": "e462a00929b3bf69236108f371f73f9ca51953a7",
    "assets": [
      {
        "name": "IranPro-One-Beta25-arm64-v8a.apk",
        "size": 32705947,
        "digest": "sha256:52a98bb2b19cb5a1cfd7e246085bf804e95bbcefb558d39ce603a7fd52a75b36"
      },
      {
        "name": "IranPro-One-Beta25-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:c821031aea39f1c7be455d69f8a492f947b86fdc86f1ca9f1fa6f37e147d53eb"
      }
    ]
  },
  {
    "tag": "iranpro-beta24",
    "title": "IranPro One Beta 24 ARM64 TLS pilot",
    "notes": "Fast transport with five paths, larger bounded windows, lower per-frame overhead, legacy compatibility. Relay 0.4 recommended. Actual throughput depends on network and server; device validation pending. Source: f23fc48461174da77830929e340dfcf9c3ec3fea.",
    "source": "f23fc48461174da77830929e340dfcf9c3ec3fea",
    "assets": [
      {
        "name": "IranPro-One-Beta24-arm64-v8a.apk",
        "size": 32697755,
        "digest": "sha256:bc441f787225f9b0fec08dcc6013c97bb0df3472d9437d5a516a73c62d77a056"
      },
      {
        "name": "IranPro-One-Beta24-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:987fedf1871c3bad5158b4d6db39bb4f0a65cdbc81da30e38b80ab3abd0d29f2"
      }
    ]
  },
  {
    "tag": "iranpro-beta23.2",
    "title": "IranPro One Beta 23.2 ARM64 TLS pilot",
    "notes": "Manual path count 2-5, preserved across reconnects and battery saver, shows healthy/v3-compatible/actual per-flow paths. Relay 0.3 unchanged. Network and capacity can limit count; device validation pending. Source: 1e85581c001c2696156d2981b03b4ff0bee1eb0d.",
    "source": "1e85581c001c2696156d2981b03b4ff0bee1eb0d",
    "assets": [
      {
        "name": "IranPro-One-Beta23.2-arm64-v8a.apk",
        "size": 32697755,
        "digest": "sha256:a027cd336aef3b278d4dbd5052442551884528bd2ca4332ae3796d605091bb5b"
      },
      {
        "name": "IranPro-One-Beta23.2-arm64-v8a.apk.sha256",
        "size": 101,
        "digest": "sha256:00575fb12a0a1f4c8c8899adc5ec3a9c767072135d7a74d1c1fd29f5d3c63cce"
      }
    ]
  },
  {
    "tag": "iranpro-beta23.1",
    "title": "IranPro One Beta 23.1 ARM64 TLS pilot",
    "notes": "Recovery pilot reuses the exact Beta 22.2 native ARM64 AAR. Two-path mode; sanitized startup diagnostics. Relay 0.3 compatible. Actual device validation pending. Source: 40ba4ab2f1634ce7df6e78ae384e400ebc5c4049.",
    "source": "40ba4ab2f1634ce7df6e78ae384e400ebc5c4049",
    "assets": [
      {
        "name": "IranPro-One-Beta23.1-arm64-v8a.apk",
        "size": 32689563,
        "digest": "sha256:a19c3a3a103244d78b9231d9d745a72d54d46e1c853125aacaf1e265e8f7b8a0"
      },
      {
        "name": "IranPro-One-Beta23.1-arm64-v8a.apk.sha256",
        "size": 101,
        "digest": "sha256:caf96b999a21bcd8db148a94d9b3a21b79d5b87ffd1709d95311db153f7ff45b"
      }
    ]
  },
  {
    "tag": "iranpro-beta23-speed-reinstall",
    "title": "IranPro One Beta 23-speed-reinstall ARM64 TLS pilot",
    "notes": "Exact Beta 23 five-path source and verified native ARM64 AAR, only Android versionCode increased for in-place reinstall. Relay 0.3 required for five lanes. Prior connection issue not corrected; device test pending. Source: 3c8a55ad1c69e246e6e25a89a476d107fb216723.",
    "source": "3c8a55ad1c69e246e6e25a89a476d107fb216723",
    "assets": [
      {
        "name": "IranPro-One-Beta23-Speed-Reinstall-arm64-v8a.apk",
        "size": 32689563,
        "digest": "sha256:2f50766aa74e0ae7b087ef209e36bbff39b4498f77f50462da773b3dd271c652"
      },
      {
        "name": "IranPro-One-Beta23-Speed-Reinstall-arm64-v8a.apk.sha256",
        "size": 115,
        "digest": "sha256:e01ad3e1a12e172b7cf6474799aeda5d446cfe7dba0e35014cf074a63e76283d"
      }
    ]
  },
  {
    "tag": "iranpro-beta23",
    "title": "IranPro One Beta 23 ARM64 TLS pilot",
    "notes": "Optional five-path speed mode and work-conserving scheduling. Relay 0.3 required for >2 paths; old 0.2 uses two. Existing auth key unchanged. Actual device validation pending. Source: 951d10a914a5f4b783a987abc64dfa7fb00887b0.",
    "source": "951d10a914a5f4b783a987abc64dfa7fb00887b0",
    "assets": [
      {
        "name": "IranPro-One-Beta23-arm64-v8a.apk",
        "size": 32689563,
        "digest": "sha256:e23d5097b3f260bece35ddafdfa0b42cdc9005c3a6b0c32f9ca541c4d532a568"
      },
      {
        "name": "IranPro-One-Beta23-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:52664b6b301017d5c529dbdf804b7fbcd8633c3f3e2607adb0f1823f7366d726"
      }
    ]
  },
  {
    "tag": "iranpro-beta22.2-rollback",
    "title": "IranPro One Beta 22.2-rollback ARM64 TLS pilot",
    "notes": "Exact Beta 22.2 source and native ARM64 AAR, only Android versionCode increased to enable in-place rollback from Beta 23.1. Use Relay 0.2. Device validation pending. Source: 9b57a211d3d831b5203a27c9010309b55d121b85.",
    "source": "9b57a211d3d831b5203a27c9010309b55d121b85",
    "assets": [
      {
        "name": "IranPro-One-Beta22.2-Rollback-arm64-v8a.apk",
        "size": 32689563,
        "digest": "sha256:c54377ee4b401ff46d0cb907137492cae9857f091969a4ed7c5b3c936c1ca63c"
      },
      {
        "name": "IranPro-One-Beta22.2-Rollback-arm64-v8a.apk.sha256",
        "size": 110,
        "digest": "sha256:44969074c961ba25f5a7ff8745a110a37d20477b8fb9d05ac08bdc440b471331"
      }
    ]
  },
  {
    "tag": "iranpro-beta22.2",
    "title": "IranPro One Beta 22.2 ARM64 TLS pilot",
    "notes": "Automatically probes WSS reachability, skips dead profiles, picks two responsive routes, and retains ordinary Eco with only one route. Server 0.2 unchanged. Native tests passed; actual device validation pending. Source: bfd30b7858e903a92fd9c0aabc8212d95d0239f1.",
    "source": "bfd30b7858e903a92fd9c0aabc8212d95d0239f1",
    "assets": [
      {
        "name": "IranPro-One-Beta22.2-arm64-v8a.apk",
        "size": 32689563,
        "digest": "sha256:9379ab0d2a801968491e0a4ed44f8d140ea4a2f8ed440d811c11c600a53e23b9"
      },
      {
        "name": "IranPro-One-Beta22.2-arm64-v8a.apk.sha256",
        "size": 101,
        "digest": "sha256:4356bae8d583e10de8d007b7dd0afdad584210b1dc0c111f4391bbd80c641e59"
      }
    ]
  },
  {
    "tag": "iranpro-beta22.1",
    "title": "IranPro One Beta 22.1 ARM64 TLS pilot",
    "notes": "Android trust store, explicit per-lane TLS handshake, classified errors, same-lane DNS retry. Server 0.2 unchanged. Native tests passed; actual device validation pending. Source: f65c0c30c38f434020df9be2c7bc7b76857ddb20.",
    "source": "f65c0c30c38f434020df9be2c7bc7b76857ddb20",
    "assets": [
      {
        "name": "IranPro-One-Beta22.1-arm64-v8a.apk",
        "size": 32673179,
        "digest": "sha256:2a1561d7e637ad35a7269822d7e7356e713b4671436a0e3d52f24eadc655998f"
      },
      {
        "name": "IranPro-One-Beta22.1-arm64-v8a.apk.sha256",
        "size": 101,
        "digest": "sha256:a4af3e041bc8bb03aa14801120ee9c44c5f4fef96acd073be3de5dfbc7cacd79"
      }
    ]
  },
  {
    "tag": "iranpro-beta22",
    "title": "IranPro One Beta 22 Universal (stable signature)",
    "notes": "Native Go sing-box WSS bonding outbound; no SOCKS transport in the bonding path. Server 0.2 unchanged. Native WSS relay integration and generated config tests passed; actual device not yet tested. Source: da0187f06a5727939a034473d186fb15eae2888a. Stable signature preserved.",
    "source": "da0187f06a5727939a034473d186fb15eae2888a",
    "assets": [
      {
        "name": "IranPro-One-Beta22-arm64-v8a.apk",
        "size": 29748635,
        "digest": "sha256:ef4fea2552bc9747c08871a31ad3c79d2479ca5a903024bfb0eb9bbcfe3625a8"
      },
      {
        "name": "IranPro-One-Beta22-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:6ad6d31e459f84e3425539a3449521c4300abeca49d5598e68ec57cc00bc2866"
      },
      {
        "name": "IranPro-One-Beta22-armeabi-v7a.apk",
        "size": 29633949,
        "digest": "sha256:f3c7cdbcf0df2c298dcdf794d5a2ff365eebe989408b196f2c69c70612059a0a"
      },
      {
        "name": "IranPro-One-Beta22-armeabi-v7a.apk.sha256",
        "size": 101,
        "digest": "sha256:99c29155fad58c640b5d54deb79429f1d10a76951d3dc38a8eeb8700d41b9d93"
      },
      {
        "name": "IranPro-One-Beta22-Universal.apk",
        "size": 130100835,
        "digest": "sha256:32c3568017b6b1ca6979b4b67c0de9e4058f05ccfc420439680577d393d9b23e"
      },
      {
        "name": "IranPro-One-Beta22-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:ce87899da5e4c4a77d159cd3b11b1bf7e212e43ae5406c46ff60f7066c2ade57"
      },
      {
        "name": "IranPro-One-Beta22-x86.apk",
        "size": 32697749,
        "digest": "sha256:1ffbb3c20d62c1ea84ba35b407e11116beabfa4caac2e02876549caae07eb7c7"
      },
      {
        "name": "IranPro-One-Beta22-x86.apk.sha256",
        "size": 93,
        "digest": "sha256:c004dbdb081f09ec30cbd5a37105d8131bd701c4f708ef0fdbc06a017950fc86"
      },
      {
        "name": "IranPro-One-Beta22-x86_64.apk",
        "size": 31661464,
        "digest": "sha256:1da1f292a07059df98ba130d8037a2927386de483293bd257338fa6f9e15d3ec"
      },
      {
        "name": "IranPro-One-Beta22-x86_64.apk.sha256",
        "size": 96,
        "digest": "sha256:08ea0d6ca59edf05b74b6ec1d49d1229d6fb8e7a86836fc4b9b2dfbf35909490"
      }
    ]
  },
  {
    "tag": "iranpro-beta21.2",
    "title": "IranPro One Beta 21.2 Universal (stable signature)",
    "notes": "Eco-only WSS Bonding 0.2 with dedicated authenticated SOCKS listener per lane, VPN DNS retry and detailed handshake errors. Server 0.2 unchanged. Local real sing-box SOCKS-to-WSS integration test passed; actual device not yet tested. Source: a1d1b71017803edbca1c971a91c53766f1d56018. Stable signature preserved.",
    "source": "a1d1b71017803edbca1c971a91c53766f1d56018",
    "assets": [
      {
        "name": "IranPro-One-Beta21.2-arm64-v8a.apk",
        "size": 29719963,
        "digest": "sha256:2fde02119a3e2eb62344e8cb31b6956fd63881340e397ab689afb1d9dcd670da"
      },
      {
        "name": "IranPro-One-Beta21.2-arm64-v8a.apk.sha256",
        "size": 101,
        "digest": "sha256:bdb57d18e3c0269c2e6eb695d87dc580b420299c288a039b37dea0a7d370ea4e"
      },
      {
        "name": "IranPro-One-Beta21.2-armeabi-v7a.apk",
        "size": 29605277,
        "digest": "sha256:ba22d59cef9eecc1b3ae31984a7e6f98fbfc1ebefad80ee21fb8913193b9d83e"
      },
      {
        "name": "IranPro-One-Beta21.2-armeabi-v7a.apk.sha256",
        "size": 103,
        "digest": "sha256:8c04db64ebf7b59833c8fbc88fbc21acd43285a36175fe08bcb83232e07e1670"
      },
      {
        "name": "IranPro-One-Beta21.2-Universal.apk",
        "size": 129953379,
        "digest": "sha256:d4b5aff6a8953eba242856e3ab9f0d4e4a3cc9fb4b31716b6dfa850e2a7a08b7"
      },
      {
        "name": "IranPro-One-Beta21.2-Universal.apk.sha256",
        "size": 101,
        "digest": "sha256:6fa3537b24888b9ce33f18ea73a739174555e3302f2da658c69f096f1ec2ee3b"
      },
      {
        "name": "IranPro-One-Beta21.2-x86.apk",
        "size": 32669077,
        "digest": "sha256:6d01beb9a8a936998ef4bac43a27f7b5af896c4f8fe7cbe472b6a30aa6448e2b"
      },
      {
        "name": "IranPro-One-Beta21.2-x86.apk.sha256",
        "size": 95,
        "digest": "sha256:6b6f0b574e2b115ccb17f0a1d23cb906023ca75016584f03cff1b0d7bc94c253"
      },
      {
        "name": "IranPro-One-Beta21.2-x86_64.apk",
        "size": 31628696,
        "digest": "sha256:576c2e4bc43ea686430ebe26de78d1aeb83ed3a7b0a07104f9171e45329cab5d"
      },
      {
        "name": "IranPro-One-Beta21.2-x86_64.apk.sha256",
        "size": 98,
        "digest": "sha256:e5c59d1d715cdb47b24bad3e9a2fe3a3e397bc6758f9830ee148ff9a93f588ee"
      }
    ]
  },
  {
    "tag": "iranpro-beta21.1",
    "title": "IranPro One Beta 21.1 Universal (stable signature)",
    "notes": "Eco-only WSS Bonding 0.2 with public HTTPS 443 and local reverse proxy, automatic port migration, same-host distinct configs, lane errors, and new-flow Eco fallback. Local TLS upgrade and two-lane test passed; actual Cloudflare and device not yet tested. Source: 14560feedc5392e8ff63aa84965e13ff093f105e. Stable signature preserved.",
    "source": "14560feedc5392e8ff63aa84965e13ff093f105e",
    "assets": [
      {
        "name": "IranPro-One-Beta21.1-arm64-v8a.apk",
        "size": 29715867,
        "digest": "sha256:0d42a3a5fd41753431dc65697adcb3c95734d5cbc1b6057eb35d65c2e99078bc"
      },
      {
        "name": "IranPro-One-Beta21.1-arm64-v8a.apk.sha256",
        "size": 101,
        "digest": "sha256:97efc16b501af4a97ee0be28d898ede7ccf3cdc90951f0335b42b56fd724d83b"
      },
      {
        "name": "IranPro-One-Beta21.1-armeabi-v7a.apk",
        "size": 29601181,
        "digest": "sha256:ed9b8ea62f6584ed9df2105630e01002e2d5c379d64e7fff36ef68b004cf9ecc"
      },
      {
        "name": "IranPro-One-Beta21.1-armeabi-v7a.apk.sha256",
        "size": 103,
        "digest": "sha256:6286a30e6daf09ee65ad72e3309e9db8cd4321990aa89001c931eb19bc2734a3"
      },
      {
        "name": "IranPro-One-Beta21.1-Universal.apk",
        "size": 129953379,
        "digest": "sha256:190874935e2fbf08960b1bf3ba1fe51f228e4801baa731886650eb2e51170b2a"
      },
      {
        "name": "IranPro-One-Beta21.1-Universal.apk.sha256",
        "size": 101,
        "digest": "sha256:ddaa5b159a51229e71d875fc544e89b813d2b2875131a562db99ae33c7d6529f"
      },
      {
        "name": "IranPro-One-Beta21.1-x86.apk",
        "size": 32664981,
        "digest": "sha256:776d9fff1eb032955e9c3c06f371747508c459d024e7a81bc72a2cfe5f7c5d20"
      },
      {
        "name": "IranPro-One-Beta21.1-x86.apk.sha256",
        "size": 95,
        "digest": "sha256:1fed9978ddc9529a481a43cff8005af8f866d0bac7589280d33d426ec6c0c148"
      },
      {
        "name": "IranPro-One-Beta21.1-x86_64.apk",
        "size": 31628696,
        "digest": "sha256:1d19f35d6e8617d88a9bc989b1fdc0806eb8c6014b4421911baf909bcc3ac4aa"
      },
      {
        "name": "IranPro-One-Beta21.1-x86_64.apk.sha256",
        "size": 98,
        "digest": "sha256:a362d0089d8e5a4ea8b8d31f4a7cefafac80edf3d6b1896a38f2de5eb6f7e9c0"
      }
    ]
  },
  {
    "tag": "iranpro-beta21",
    "title": "IranPro One Beta 21 Universal (stable signature)",
    "notes": "Experimental Eco-only two-path TCP bonding. Requires separately installed relay and private TLS token; off by default. TCP 80/443 only; no seamless failover, UDP bonding, or production quotas. Source: b6a598ff07ae9da1c645159ee34a670a79d302e4. Existing signature verified. Local integration tested, real devices and public servers not yet tested.",
    "source": "b6a598ff07ae9da1c645159ee34a670a79d302e4",
    "assets": [
      {
        "name": "IranPro-One-Beta21-arm64-v8a.apk",
        "size": 29711771,
        "digest": "sha256:04ef8bdb48a6e0d1b1ca3a5c10c664191f561f74e1d64678d91736300a1ffc45"
      },
      {
        "name": "IranPro-One-Beta21-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:402929d9f955a7fc8b929fcd6d8aab519b5fda6c3afd0b3fdaa328b3ea1268ae"
      },
      {
        "name": "IranPro-One-Beta21-armeabi-v7a.apk",
        "size": 29597085,
        "digest": "sha256:3e92e67e392535daeaa7f4777ee93a8ece1952510f4a673c5dc130dd637b68b7"
      },
      {
        "name": "IranPro-One-Beta21-armeabi-v7a.apk.sha256",
        "size": 101,
        "digest": "sha256:ad1fa91455f8cfcb9916484d61a250b5c4eb6f21b55f1e1a639a1d924fbe6760"
      },
      {
        "name": "IranPro-One-Beta21-Universal.apk",
        "size": 129949283,
        "digest": "sha256:4045890602906cd7540e0a28e7dd3bba06c371054996b5ef4c28b42684d22459"
      },
      {
        "name": "IranPro-One-Beta21-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:a6670d205ac4e2cc021479805e539e04edcf1304faa52905d6629f8f0e96b747"
      },
      {
        "name": "IranPro-One-Beta21-x86.apk",
        "size": 32660885,
        "digest": "sha256:0e6d423e360d395b68de4a6c6658f1d4ce3be17297dd092637cd00935e85e3b8"
      },
      {
        "name": "IranPro-One-Beta21-x86.apk.sha256",
        "size": 93,
        "digest": "sha256:5d54e795fa6d32f275e0c55e8592b2afb215e771f37168bd3df8fc8240d6bf41"
      },
      {
        "name": "IranPro-One-Beta21-x86_64.apk",
        "size": 31624600,
        "digest": "sha256:60029aaec1fbffacb465400134be3c5c15509256b51a3627cf794b77b2c7c902"
      },
      {
        "name": "IranPro-One-Beta21-x86_64.apk.sha256",
        "size": 96,
        "digest": "sha256:47b90a25e10dd46a912f71fa76dac9f0262eb524689ff61f48864a4b5a33a7cb"
      }
    ]
  },
  {
    "tag": "iranpro-beta20.2",
    "title": "IranPro One Beta 20.2 Universal (stable signature)",
    "notes": "Correction to match approved Network Atlas 04 design: enlarged globe, shield status, account pill, four info cards and four-tab navigation. Existing connectivity logic and faster initial verification retained. Compatible with Panel 3.2.5. Source: 8196ddda1ea4b903424eed1e913d51cd9fe5f0a6. Existing signing certificate verified. Updates Beta20 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "8196ddda1ea4b903424eed1e913d51cd9fe5f0a6",
    "assets": [
      {
        "name": "IranPro-One-Beta20.2-arm64-v8a.apk",
        "size": 29703579,
        "digest": "sha256:8b4fc5ba529e8a543f995604c30e0e4fbc91d55863708a5f8a7bdf3a394a70c2"
      },
      {
        "name": "IranPro-One-Beta20.2-arm64-v8a.apk.sha256",
        "size": 101,
        "digest": "sha256:f2129f4aca5cd811fc1fcae5e3c00fbec9dc703fa889abe5395f68b16e9d32d5"
      },
      {
        "name": "IranPro-One-Beta20.2-armeabi-v7a.apk",
        "size": 29588893,
        "digest": "sha256:c3d0ce772f7aca8fe245a728c32c49cbc172e0f034c53f7df32fe12aacf49b12"
      },
      {
        "name": "IranPro-One-Beta20.2-armeabi-v7a.apk.sha256",
        "size": 103,
        "digest": "sha256:999928c3274915b6553e6dd6e5aaf2006cea52d7c3ad754e8b3aa202a97adc95"
      },
      {
        "name": "IranPro-One-Beta20.2-Universal.apk",
        "size": 129936995,
        "digest": "sha256:b3760f78199ed5de202f644dea0994e4d38bc4b7736bedd0c6f912665d3263a9"
      },
      {
        "name": "IranPro-One-Beta20.2-Universal.apk.sha256",
        "size": 101,
        "digest": "sha256:bee502f46f3351be7eeda8ab02c7d625b2d7b25ad2a7ab87f8442324c2443419"
      },
      {
        "name": "IranPro-One-Beta20.2-x86.apk",
        "size": 32652693,
        "digest": "sha256:652fde5279192fafecc8864001e4b31efedc6f0ce45c7266b65bc3c87640b4b3"
      },
      {
        "name": "IranPro-One-Beta20.2-x86.apk.sha256",
        "size": 95,
        "digest": "sha256:778a9b92cffab4c9c0b9f7140f95a2fae96fd0fbe6e2093306af4ee23271fd0a"
      },
      {
        "name": "IranPro-One-Beta20.2-x86_64.apk",
        "size": 31616408,
        "digest": "sha256:2c5791b837f70eea087f4fc1b2956010714e02b225c24c7ea3818bcccc607f83"
      },
      {
        "name": "IranPro-One-Beta20.2-x86_64.apk.sha256",
        "size": 98,
        "digest": "sha256:9bb05e098d93589ccad6234beb51d65a6217c7d23a8084ba7b26fbda5233211e"
      }
    ]
  },
  {
    "tag": "iranpro-beta20.1",
    "title": "IranPro One Beta 20.1 Universal (stable signature)",
    "notes": "Correction to match approved Network Atlas 04 design: enlarged globe, shield status, account pill, four info cards and four-tab navigation. Existing connectivity logic and faster initial verification retained. Compatible with Panel 3.2.5. Source: f252634eaf6268f39a9a48c277d43e899bb18d43. Existing signing certificate verified. Updates Beta20 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "f252634eaf6268f39a9a48c277d43e899bb18d43",
    "assets": [
      {
        "name": "IranPro-One-Beta20.1-arm64-v8a.apk",
        "size": 29703579,
        "digest": "sha256:bbbc56603152adbc337d9104bec7947a99d44f89307eb086099e52d0a277c649"
      },
      {
        "name": "IranPro-One-Beta20.1-arm64-v8a.apk.sha256",
        "size": 101,
        "digest": "sha256:b55a81386779bf880929c3eaa402a4709a6ba708680670885185a716314f1bd0"
      },
      {
        "name": "IranPro-One-Beta20.1-armeabi-v7a.apk",
        "size": 29588893,
        "digest": "sha256:955e327683b53699d546d07012258bff658cff07fafada2b532a36dd39ee8680"
      },
      {
        "name": "IranPro-One-Beta20.1-armeabi-v7a.apk.sha256",
        "size": 103,
        "digest": "sha256:426d43743d6f5236639a0aa0961af2a26dae4ec4c6e32dcc085a8acbcbb809d8"
      },
      {
        "name": "IranPro-One-Beta20.1-Universal.apk",
        "size": 129936995,
        "digest": "sha256:407bac794b1073fc7b8d158617d449e18c1c63c66f86033c7480eda36b31222e"
      },
      {
        "name": "IranPro-One-Beta20.1-Universal.apk.sha256",
        "size": 101,
        "digest": "sha256:ca13ac774e9bb171538797c81991e1ea2b596b4eb9c4276cd8b369d29505d5d9"
      },
      {
        "name": "IranPro-One-Beta20.1-x86.apk",
        "size": 32652693,
        "digest": "sha256:2edd4406d002602eb2c718ebe5bb962fc176e4f91d1d50a8b12bdd44aa5702c7"
      },
      {
        "name": "IranPro-One-Beta20.1-x86.apk.sha256",
        "size": 95,
        "digest": "sha256:7a3902285a7eb671cebe36221bb0a713dd990ff81825d9f919b1559fa54f1424"
      },
      {
        "name": "IranPro-One-Beta20.1-x86_64.apk",
        "size": 31616408,
        "digest": "sha256:807d4c2640c752b3ea6770191ce24ef0f663326b990f8264c00dd109593f8dd1"
      },
      {
        "name": "IranPro-One-Beta20.1-x86_64.apk.sha256",
        "size": 98,
        "digest": "sha256:1d1e49eb2db10796dfa82e04c98023afcaef2e85033493c78b15a6a25caf8eea"
      }
    ]
  },
  {
    "tag": "iranpro-beta20",
    "title": "IranPro One Beta 20 Universal (stable signature)",
    "notes": "Network Atlas with original IP logo, animated globe and shorter initial verification retries. Compatible with Panel 3.2.5. Source: a47af648930aa06ab07743903fcff9ada3072756. Existing signing certificate verified. Updates Beta19 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "a47af648930aa06ab07743903fcff9ada3072756",
    "assets": [
      {
        "name": "IranPro-One-Beta20-arm64-v8a.apk",
        "size": 29694860,
        "digest": "sha256:b67627fa594da651fac027ceeed1abd50ac223d9ddde2bd6ceb97027c428501d"
      },
      {
        "name": "IranPro-One-Beta20-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:41be421245dd1e546a1c8b5bee1c1274382d420d734ce1c7d7e8dd8ae2125dd0"
      },
      {
        "name": "IranPro-One-Beta20-armeabi-v7a.apk",
        "size": 29580174,
        "digest": "sha256:9026d6a9d951846f5691441283b6cfd91f4b55e86fb769facc739b8c032d1833"
      },
      {
        "name": "IranPro-One-Beta20-armeabi-v7a.apk.sha256",
        "size": 101,
        "digest": "sha256:a0d387accfcfa6ab6d4b1644818a9b6e3d8170ebd87750b55fd7edfc8845c91d"
      },
      {
        "name": "IranPro-One-Beta20-Universal.apk",
        "size": 129928276,
        "digest": "sha256:4a45058b1579fcc5c4aa9597ed5938fdf2f86f3c15a4f599c92d71b5abe24a05"
      },
      {
        "name": "IranPro-One-Beta20-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:69df7af4ea99f3303bf38d66f8eed40b3f730fbef89d6b49c54a1f8afdf797e1"
      },
      {
        "name": "IranPro-One-Beta20-x86.apk",
        "size": 32643974,
        "digest": "sha256:1a0d25389f4290d5352cf5f91abb9a489e0a9dc5ec114a4d9468710cef4046cc"
      },
      {
        "name": "IranPro-One-Beta20-x86.apk.sha256",
        "size": 93,
        "digest": "sha256:0822a20b11ab9240d7320aede1364da31ddbf01e14ed76b07bc500fb132cb563"
      },
      {
        "name": "IranPro-One-Beta20-x86_64.apk",
        "size": 31607689,
        "digest": "sha256:424cd44614f54678eaa1e27a20c7ac60b685a0501e71f2a8c2959c65968c8760"
      },
      {
        "name": "IranPro-One-Beta20-x86_64.apk.sha256",
        "size": 96,
        "digest": "sha256:3f3fdce272cc5dd5663cf3ff661800d24c4ba24eb1b1734975979d63bff4c951"
      }
    ]
  },
  {
    "tag": "iranpro-beta19",
    "title": "IranPro One Beta 19 Universal (stable signature)",
    "notes": "Independent accounts, compatible MUX and Eco TLS fragmentation. Compatible with Panel 3.2.4. Source: 2475addf342eadab12a3ab2b3b45323b8176e112. Existing signing certificate verified. Updates Beta18 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "2475addf342eadab12a3ab2b3b45323b8176e112",
    "assets": [
      {
        "name": "IranPro-One-Beta19-arm64-v8a.apk",
        "size": 29690692,
        "digest": "sha256:aef5157ffb281de271c2c910943c3fe34c7f7b2cab2aca27b08d1cfee76ea97d"
      },
      {
        "name": "IranPro-One-Beta19-arm64-v8a.apk.sha256",
        "size": 99,
        "digest": "sha256:264f44ee978281c139f08fcabf35a367a2a4ef376df5b882107cffdf70333c34"
      },
      {
        "name": "IranPro-One-Beta19-armeabi-v7a.apk",
        "size": 29576006,
        "digest": "sha256:695c8e11536f379e9fbd5743c10c58fa8face18ba564cb1b6659e385a44e1414"
      },
      {
        "name": "IranPro-One-Beta19-armeabi-v7a.apk.sha256",
        "size": 101,
        "digest": "sha256:25264a116fb0d183ed09351f77e84e31ebfaf7d597b25acc11746cbd335eadcc"
      },
      {
        "name": "IranPro-One-Beta19-Universal.apk",
        "size": 129924108,
        "digest": "sha256:16dfa06773ab5a2fcea07767b4ec9d8c0bf3e6df1203f6a711fe3bc8b1108356"
      },
      {
        "name": "IranPro-One-Beta19-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:865f37ae40a47a688c3edf20c069e9d80ce64e5474575be8871d0ca3e1ef112c"
      },
      {
        "name": "IranPro-One-Beta19-x86.apk",
        "size": 32639806,
        "digest": "sha256:905127522e1e831e75007922bd1c93b0803fbd1500d57aa3f0f3c2ccd017b45c"
      },
      {
        "name": "IranPro-One-Beta19-x86.apk.sha256",
        "size": 93,
        "digest": "sha256:a208aeafb707d72df47b169c7c9453c2d03f767026f8cdc69c076402cde37149"
      },
      {
        "name": "IranPro-One-Beta19-x86_64.apk",
        "size": 31603521,
        "digest": "sha256:5d68cf7f71ca8243b98dbd95c8f5dd3a73b3e4196924f6ecf2e75f592a5c558f"
      },
      {
        "name": "IranPro-One-Beta19-x86_64.apk.sha256",
        "size": 96,
        "digest": "sha256:520a8fce0f191de74223380d0cc4ded2f9e657ac72c0645f5c5c0b6fa9be8a01"
      }
    ]
  },
  {
    "tag": "iranpro-beta18",
    "title": "IranPro One Beta 18 Universal (stable signature)",
    "notes": "Adaptive network tuning, redesigned menu and connection settings. Sales transport retained. Compatible with Panel 3.2.4. Source: 2874675e8656ba06ca8bffb03d5cc23abf1a456f. Existing signing certificate verified. Updates Beta17 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "2874675e8656ba06ca8bffb03d5cc23abf1a456f",
    "assets": [
      {
        "name": "IranPro-One-Beta18-Universal.apk",
        "size": 129920012,
        "digest": "sha256:46ee82c7ea8242e9fef208f165e321c1116f43b6a5507577cefda94c51562976"
      },
      {
        "name": "IranPro-One-Beta18-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:f8340ef3d82ef1540268758fbd37ed6b07ca81e04f20a83f072a39bea8118e60"
      }
    ]
  },
  {
    "tag": "iranpro-beta17",
    "title": "IranPro One Beta 17 Universal (stable signature)",
    "notes": "Panel DNS recovery with verified IPv4 fallback and intact HTTPS hostname validation. Compatible with Panel 3.2.4. Source: 6feeee606302848f7cf642d6fb97c31e7afe64bf. Existing signing certificate verified. Updates Beta16 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "6feeee606302848f7cf642d6fb97c31e7afe64bf",
    "assets": [
      {
        "name": "IranPro-One-Beta17-Universal.apk",
        "size": 129911820,
        "digest": "sha256:d8afbd7a4ad930edf0b691be1348897ec6c85e6fe829b11c9169e70ad089371b"
      },
      {
        "name": "IranPro-One-Beta17-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:a267df7e9c50b6b468904380d0077ea95307461676af0bd5a1dc43924c106f3d"
      }
    ]
  },
  {
    "tag": "iranpro-beta16",
    "title": "IranPro One Beta 16 Universal (stable signature)",
    "notes": "Resilient receipt uploads with fixed length, smaller chunks, transient retries and adaptive fallback. Compatible with Panel 3.2.4. Source: 13a9de6596ded94f0a901b81b1b265bc493f7e01. Existing signing certificate verified. Updates Beta15 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "13a9de6596ded94f0a901b81b1b265bc493f7e01",
    "assets": [
      {
        "name": "IranPro-One-Beta16-Universal.apk",
        "size": 128579846,
        "digest": "sha256:b06e5a02b0783066ecf30e15007062c8260cb38d525fe36787b473db1b54a56d"
      },
      {
        "name": "IranPro-One-Beta16-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:4f1ccd6cb26f5e8d8ba286a456030eb1745a0abf767741ff3bce42363e94df17"
      }
    ]
  },
  {
    "tag": "iranpro-beta15-final",
    "title": "IranPro One Beta 15 Universal (stable signature)",
    "notes": "Responsive welcome, dedicated subscription import, animated VPN connection, order timeline and polling, automatic first subscription import, nameless Eco/Elite orders. Requires Panel 3.2.4. Source: 6563635f63c76a18e10d74e930c31f47a4989c53. Existing signing certificate verified. Updates Beta14 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "6563635f63c76a18e10d74e930c31f47a4989c53",
    "assets": [
      {
        "name": "IranPro-One-Beta15-Universal.apk",
        "size": 128579846,
        "digest": "sha256:a5d9f3573805d8e00c0beef1ef69ae068d202e20a4b04a01e89a090a3a80e795"
      },
      {
        "name": "IranPro-One-Beta15-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:0cc1dc85ad03e656113353931285443ecc1113d423700571ef7c658e474f750a"
      }
    ]
  },
  {
    "tag": "iranpro-beta15",
    "title": "IranPro One Beta 15 Universal (stable signature)",
    "notes": "Responsive welcome, dedicated subscription import, animated VPN connection, order timeline and polling, automatic first subscription import, nameless Eco/Elite orders. Requires Panel 3.2.4. Source: 7fdc23ee1c58f6f070e1395e8e3180abeae3982e. Existing signing certificate verified. Updates Beta14 with the same certificate; only older differently signed versions require uninstall. Automated layout and local proxy tests passed; not physically tested.",
    "source": "7fdc23ee1c58f6f070e1395e8e3180abeae3982e",
    "assets": [
      {
        "name": "IranPro-One-Beta15-Universal.apk",
        "size": 128579846,
        "digest": "sha256:54be96e934cacc5a438e50585b9914ffb6311d802102376b4029d36a2122b2c3"
      },
      {
        "name": "IranPro-One-Beta15-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:3de8219e2a558db87a6bc3ad4c3475e0b68557c753114358e2fecdd2a9ec760a"
      }
    ]
  },
  {
    "tag": "iranpro-beta14",
    "title": "IranPro One Beta 14 Universal (stable signature)",
    "notes": "Eight redesigned screens, blue midnight theme, verified mint connection state, responsive purchase and receipt forms, low-data ping. Source: 3843e55c4ed1c737ad261678385e625d23a720c7. Existing signing certificate verified. Backup and uninstall previous differently signed IranPro APK before installing. Automated layout and local proxy tests passed; not physically tested.",
    "source": "3843e55c4ed1c737ad261678385e625d23a720c7",
    "assets": [
      {
        "name": "IranPro-One-Beta14-Universal.apk",
        "size": 128575750,
        "digest": "sha256:15e9b6069fb68b758609bd4373ab5024ac82166400931660cd6872e65d8535c1"
      },
      {
        "name": "IranPro-One-Beta14-Universal.apk.sha256",
        "size": 99,
        "digest": "sha256:1a120f8830a28ecdfc2404f7ac915ee3b6036a3af0d11ee8a45ae42513100e09"
      }
    ]
  }
]''')
def gh(*args, missing=False):
    for attempt in range(3):
        p = subprocess.run(["gh", *args], text=True, capture_output=True)
        if p.returncode == 0:
            return p.stdout
        if missing and "HTTP 404" in p.stderr:
            return None
        if attempt == 2:
            raise RuntimeError(f"{args[0]} {args[1]}: " + (p.stderr.strip() or "GitHub command failed"))
        time.sleep(2**attempt)
def api(path, missing=False):
    result = gh("api", path, missing=missing)
    return json.loads(result) if result is not None else None
def find_dest(tag):
    # GitHub's /releases/tags/{tag} endpoint does not return draft releases.
    # Enumerate authenticated release listings, then retrieve the matching ID.
    page = 1
    matches = []
    while True:
        batch = api(f"repos/{DEST}/releases?per_page=100&page={page}")
        matches.extend(r for r in batch if r["tag_name"] == tag)
        if len(batch) < 100:
            break
        page += 1
    if len(matches) > 1:
        raise RuntimeError("Multiple destination drafts; refusing ambiguous publication")
    return api(f"repos/{DEST}/releases/{matches[0]['id']}") if matches else None
def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as file:
        for chunk in iter(lambda: file.read(1024*1024), b""):
            h.update(chunk)
    return "sha256:" + h.hexdigest()
def metadata(assets):
    return {a["name"]: (a["size"], a["digest"]) for a in assets}
def verify_source(r):
    s = api(f"repos/{SOURCE}/releases/tags/{r['tag']}")
    if metadata(s["assets"]) != metadata(r["assets"]) or s["draft"]:
        raise RuntimeError("Source asset metadata changed; refused")
    return s
def verify_dest(r, d):
    actual = metadata(d["assets"])
    expected = metadata(r["assets"])
    if any(name not in expected or value != expected[name] for name,value in actual.items()):
        raise RuntimeError("Destination contains conflicting assets; will not overwrite")
    if d["draft"] and d["target_commitish"] != r["source"]:
        raise RuntimeError("Draft targets another commit; will not publish")
    if not d["prerelease"]:
        raise RuntimeError("Existing destination is not a prerelease; will not modify")
    return set(expected) - set(actual)
def migrate(r, dry):
    tag = r["tag"]
    verify_source(r)
    target = api(f"repos/{DEST}/commits/{r['source']}")
    if target["sha"] != r["source"]:
        raise RuntimeError("Source commit not present in IranPro")
    tagref = api(f"repos/{DEST}/git/ref/tags/{tag}", missing=True)
    if tagref:
        obj = tagref["object"]
        for _ in range(5):
            if obj["type"] != "tag":
                break
            obj = api(f"repos/{DEST}/git/tags/{obj['sha']}")["object"]
        if obj["type"] != "commit" or obj["sha"] != r["source"]:
            raise RuntimeError("Destination tag points to another commit; will not overwrite")
    d = find_dest(tag)
    missing = verify_dest(r,d) if d else {a["name"] for a in r["assets"]}
    if d and not missing and not d["draft"]:
        print(f"ALREADY VERIFIED {tag}", flush=True)
        return
    if d and d["draft"] and not missing:
        print(f"RESUMING COMPLETE DRAFT {tag}", flush=True)
    if dry:
        print(f"READY {tag}: {len(missing)} assets", flush=True)
        return
    need = sum(a["size"] for a in r["assets"] if a["name"] in missing)
    if shutil.disk_usage(tempfile.gettempdir()).free < need + 64*1024*1024:
        raise RuntimeError("Insufficient temporary disk space")
    with tempfile.TemporaryDirectory(prefix="iranpro-release-") as directory:
        folder = pathlib.Path(directory)
        for a in r["assets"]:
            if a["name"] not in missing:
                continue
            gh("release","download",tag,"--repo",SOURCE,"--dir",directory,"--pattern",a["name"],"--clobber")
            path = folder / a["name"]
            if path.stat().st_size != a["size"] or digest(path) != a["digest"]:
                raise RuntimeError(f"Hash or size mismatch: {path.name}")
        if not d:
            gh("release","create",tag,"--repo",DEST,"--target",r["source"],"--draft","--prerelease","--latest=false","--title",r["title"],"--notes",r["notes"]+"\n\nArchived beta: original APK bytes and signature preserved.")
        for name in sorted(missing):
            # Do not use --clobber on destination. Re-run safely after interruption.
            gh("release","upload",tag,str(folder/name),"--repo",DEST)
        d = find_dest(tag)
        if not d or verify_dest(r,d):
            raise RuntimeError("Destination still incomplete")
        if d["draft"]:
            gh("api","--method","PATCH",f"repos/{DEST}/releases/{d['id']}","-F","draft=false","-f","make_latest=false")
        d = api(f"repos/{DEST}/releases/tags/{tag}")
        if d["draft"] or verify_dest(r,d):
            raise RuntimeError("Final verification failed")
        print(f"PUBLISHED {tag}: {len(r['assets'])} assets, SHA256 verified", flush=True)
def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--only", choices=[r["tag"] for r in MANIFEST])
    args = parser.parse_args()
    for repo in [SOURCE,DEST]:
        p = api(f"repos/{repo}")
        if not p["permissions"].get("pull") or (repo == DEST and not p["permissions"].get("push")):
            raise SystemExit(f"Insufficient GitHub access for {repo}")
    if api(f"repos/{DEST}")["private"]:
        raise SystemExit("Destination unexpectedly private")
    failures=[]
    for r in MANIFEST:
        if args.only and args.only != r["tag"]:
            continue
        try:
            migrate(r,args.dry_run)
        except Exception as e:
            print(f"FAILED {r['tag']}: {e}", flush=True)
            failures.append(r["tag"])
    if failures:
        raise SystemExit("Incomplete: " + ", ".join(failures))
    print("ALL SELECTED RELEASES VERIFIED; originals left intact.", flush=True)
if __name__ == "__main__":
    main()
