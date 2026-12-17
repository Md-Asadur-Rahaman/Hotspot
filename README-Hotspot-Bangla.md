# Hotspot — অফলাইন লোকাল মেসেঞ্জার (Android)

**প্রজেক্ট সংস্করণ:** 3.5.1  
**Application ID:** `com.example.hotspot`  
**সর্বনিম্ন Android:** Android 9 (API 28)  
**Build SDK:** Android API 36  
**প্রোগ্রামিং ভাষা:** Kotlin  
**UI:** Jetpack Compose + Material 3

Hotspot হলো একই Wi-Fi নেটওয়ার্ক বা ফোনের Hotspot-এ যুক্ত Android ডিভাইসগুলোর মধ্যে সরাসরি মেসেজ, ফাইল ও মিডিয়া আদান-প্রদানের জন্য তৈরি একটি স্থানীয় (local-network) অ্যাপ। সাধারণ ব্যবহারে কোনো ক্লাউড মেসেজিং সার্ভারের প্রয়োজন হয় না। তবে এই সংস্করণকে এখনো পরীক্ষামূলক (prototype) হিসেবে বিবেচনা করতে হবে; নিচের সীমাবদ্ধতা ও পরীক্ষার ফলাফল অবশ্যই পড়ুন।

---

## ১. এই সোর্স কোডে থাকা ফিচার

### সংযোগ ও ডিভাইস
- Host/Client ভিত্তিক TCP সংযোগ।
- Host ডিভাইসে TCP সার্ভার চালু এবং Client ডিভাইস থেকে IP ও Port দিয়ে সংযোগ।
- একই LAN-এ NSD/mDNS দিয়ে ডিভাইস খোঁজার ব্যবস্থা।
- QR কোড তৈরি ও CameraX/ML Kit দিয়ে QR স্ক্যান।
- সংরক্ষিত Peer-এর তথ্য ব্যবহার করে অ্যাপ চালু থাকা অবস্থায় পুনরায় সংযোগের চেষ্টা।
- সংযোগ বিচ্ছিন্ন হলে স্ট্যাটাস দেখানো এবং নতুন সংযোগ গ্রহণের ব্যবস্থা।

### চ্যাট
- Jetpack Compose ও Material 3 ভিত্তিক Connect, Chat এবং Settings পেজ।
- ডান পাশে নিজের এবং বাম পাশে অপর ডিভাইসের মেসেজ।
- প্রোফাইল নাম, Emoji/ছবি Avatar এবং Typing indicator।
- Swipe-to-reply, Reply preview, Reaction এবং Message selection।
- Delivered/Seen স্ট্যাটাস এবং Seen-এর জন্য Eye icon।
- মেসেজ ও Peer তথ্য Room Database-এ সংরক্ষণ।
- Chat draft ও অ্যাপের পছন্দ DataStore-এ সংরক্ষণ।
- Text message-এর জন্য Outbox/Receipt-ভিত্তিক পুনরায় পাঠানোর ব্যবস্থা।
- নির্দিষ্ট সময় পর মেসেজ মুছে ফেলা এবং Delete-after-read অপশন।

### মিডিয়া ও কল
- Chat থেকে CameraX দিয়ে ছবি তোলা।
- Voice note রেকর্ডিং।
- সমর্থিত অডিও/ভিডিও ফাইল Media3 দিয়ে Chat-এর মধ্যে চালানো।
- ফাইল আদান-প্রদানের সময় আকার, Chunk sequence ও SHA-256 যাচাই।
- WebRTC-ভিত্তিক Audio/Video call এবং কল চলাকালে Foreground Service/WakeLock।

### নিরাপত্তা ও সেটিংস
- TCP message frame-এ AES-256-GCM encryption।
- Session key আদান-প্রদানে RSA-OAEP ব্যবহার।
- Biometric/Device credential এবং PBKDF2-HMAC-SHA256 PIN verifier।
- Theme, Profile, Auto-delete, Auto-reconnect ও Notification সেটিংস।

> ফিচারের তালিকা সোর্স কোডে থাকা implementation বোঝায়; প্রতিটি ফিচার বাস্তব দুই-ডিভাইসে সফলভাবে পরীক্ষা করা হয়েছে—এমন নিশ্চয়তা নয়।

---

## ২. প্রজেক্টের ফোল্ডার কাঠামো

```text
Hotspot/
├── .github/workflows/
│   ├── build-debug.yml          # Debug APK build
│   ├── build-release.yml        # Signed Release APK build
│   └── generate-keystore.yml    # Keystore তৈরি/যাচাই
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── java/com/example/hotspot/
│   │   ├── MainActivity.kt
│   │   ├── data/                # Room, DataStore, Expiry Worker
│   │   ├── media/               # Camera, QR, voice, file, media player
│   │   ├── networking/          # TCP, NSD, protocol, WebRTC, services
│   │   └── security/            # Encryption, PIN, biometric
│   └── res/                     # App icon, theme, strings, FileProvider
├── app/build.gradle.kts
├── build.gradle.kts
├── gradle/wrapper/
└── settings.gradle.kts
```

---

## ৩. Build করার প্রয়োজনীয়তা

- JDK 17
- Android SDK Platform 36
- Android SDK Build Tools 36.0.0
- Android Gradle Plugin 8.9.1
- Gradle Wrapper 8.11.1
- Kotlin 2.2.10
- KSP 2.2.10-2.0.2
- Room 2.8.5

### Android Studio থেকে

1. ZIP Extract করুন।
2. Android Studio-তে `Hotspot-main` ফোল্ডার Open করুন।
3. Gradle Sync সম্পন্ন হতে দিন।
4. Android SDK 36 ও Build Tools 36.0.0 ইনস্টল আছে নিশ্চিত করুন।
5. USB debugging চালু করা Android 9 বা নতুন ডিভাইসে Run করুন।

### কমান্ড দিয়ে Debug APK

Linux/macOS:

```bash
chmod +x ./gradlew
./gradlew --no-daemon clean :app:testDebugUnitTest :app:assembleDebug
```

Windows PowerShell:

```powershell
.\gradlew.bat --no-daemon clean :app:testDebugUnitTest :app:assembleDebug
```

সফল হলে APK পাওয়া যাবে:

```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## ৪. GitHub Actions থেকে Debug APK

1. সম্পূর্ণ প্রজেক্ট GitHub repository-তে Push করুন।
2. GitHub repository-এর **Actions** ট্যাবে যান।
3. **Build Hotspot Debug APK** workflow নির্বাচন করুন।
4. **Run workflow** চাপুন; `main` বা `master` branch-এ Push করলেও workflow চালু হবে।
5. Build সফল হলে workflow run-এর **Artifacts** অংশ থেকে `Hotspot-Debug-APK-...` ডাউনলোড করুন।
6. Build ব্যর্থ হলে `Hotspot-Debug-Diagnostics-...` artifact ডাউনলোড করে প্রথম Failed step-এর log দেখুন।

Workflow-টি Gradle wrapper চালানোর আগে `chmod +x ./gradlew` করে। তাই ZIP থেকে GitHub-এ আপলোডের সময় executable permission না থাকলেও workflow নিজে সেটি ঠিক করার চেষ্টা করবে।

### Release APK

`.github/workflows/build-release.yml` শুধু Manual dispatch-এ চলে এবং স্থায়ী keystore-এর GitHub Actions Secrets প্রয়োজন:

- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

`generate-keystore.yml` চালাতে repository secret `GH_TOKEN`-ও প্রয়োজন হতে পারে; token-এ repository Actions secrets লেখার অনুমতি থাকতে হবে। **একবার Release APK বিতরণ করার পর একই keystore সংরক্ষণ করুন।** Keystore হারালে একই application ID-র পরবর্তী Release APK দিয়ে আগের ইনস্টলেশন আপডেট করা সম্ভব নাও হতে পারে। কোনো Secret বা Password সোর্স কোডে লিখবেন না।

---

## ৫. দুইটি Android ডিভাইসে সংযোগ পরীক্ষা

1. দুইটি ফোনকে একই Wi-Fi বা Hotspot নেটওয়ার্কে যুক্ত করুন।
2. Host ফোনে অ্যাপ খুলে Host/Server সংযোগ চালু করুন।
3. Host ফোনের বর্তমান Local IPv4 Address ও Port দেখুন।
4. Client ফোনে Host-এর IP ও Port লিখে Connect করুন অথবা QR pairing ব্যবহার করুন।
5. দুই ফোনে Microphone/Camera প্রয়োজন অনুযায়ী অনুমতি দিন।
6. প্রথমে Text message, তারপর ছবি/ফাইল, তারপর Audio call এবং Video call পরীক্ষা করুন।
7. কলের সময় দুই পাশেই Microphone capture, Remote audio এবং Video track-এর Status পর্যবেক্ষণ করুন।

**গুরুত্বপূর্ণ:** কিছু ফোনের Hotspot বা Router-এ Client/AP Isolation চালু থাকে। এতে একই Wi-Fi-তে থাকলেও দুই ফোন একে অপরের TCP Port-এ পৌঁছাতে পারে না। Router/Hotspot সেটিংসে Client isolation বন্ধ করতে হবে।

### WebRTC কলের সীমা

এই সোর্সে STUN সহায়কভাবে ব্যবহৃত হলেও TURN relay server কনফিগার করা নেই। একই LAN/Hotspot-এ Host ICE candidate দিয়ে কল কাজ করার সম্ভাবনা বেশি; ভিন্ন NAT/নেটওয়ার্কে কল সংযোগ ব্যর্থ হতে পারে। Internet-ভিত্তিক নির্ভরযোগ্য কলের জন্য নিরাপদ TURN সার্ভার, credential rotation এবং বাস্তব নেটওয়ার্ক টেস্ট প্রয়োজন।

---

## ৬. কোড পর্যালোচনায় পাওয়া গুরুত্বপূর্ণ ত্রুটি ও সীমাবদ্ধতা

এই ZIP-এর সোর্স, Gradle ফাইল, Manifest, Workflow এবং প্রধান Networking/Media/Data অংশ পরীক্ষা করা হয়েছে। নিচের বিষয়গুলো গুরুত্বপূর্ণ; এগুলোকে সমাধান হয়েছে বলে ধরে নেওয়া যাবে না।

### উচ্চ অগ্রাধিকার

1. **Peer identity যাচাই নেই:** TCP Handshake-এ RSA Public Key গ্রহণ করা হয়, কিন্তু অপর ডিভাইসের পরিচয় বা Public Key fingerprint যাচাই হয় না। ফলে একই নেটওয়ার্কে Active Man-in-the-Middle আক্রমণের ঝুঁকি থাকে। AES-GCM encryption একা Peer identity নিশ্চিত করে না। Production ব্যবহারের আগে QR/Fingerprint verification বা reviewed authenticated key exchange যোগ করতে হবে।
2. **Database encryption নেই:** Room Database-এ মেসেজ, Peer ও Outbox তথ্য অ্যাপের private storage-এ থাকে, কিন্তু Database-level encryption নেই। PIN/Biometric lock UI access নিয়ন্ত্রণ করে; এটি ডেটা at-rest encryption নয়।
3. **TURN relay অনুপস্থিত:** WebRTC কল সব নেটওয়ার্কে কাজ করবে না। একই Hotspot-এ সফলতা পেলেও Mobile data/অন্য Wi-Fi/NAT-এর মধ্যে কল আলাদা করে পরীক্ষা করতে হবে।
4. **দুই-ডিভাইসের লাইভ পরীক্ষা অসম্পন্ন:** Audio/Video-এর বাস্তব capture, network negotiation, remote playback, Bluetooth route, call interruption ও Android background lifecycle নিশ্চিত করতে দুইটি বাস্তব ফোনে পরীক্ষা দরকার।

### মাঝারি অগ্রাধিকার

5. **Offline queue সীমিত:** Text message-এর Outbox/Receipt ব্যবস্থা আছে; কিন্তু Delete/Reaction/Profile-এর মতো সব Control event-এর জন্য পূর্ণ end-to-end durable acknowledgement নেই। ফাইল ট্রান্সফার offline queue-তে থাকে না; সংযোগ সচল থাকা প্রয়োজন।
6. **Auto-delete নির্ভুল সময়ের নিশ্চয়তা দেয় না:** WorkManager/OS ব্যাটারি নীতির কারণে নির্ধারিত সময়ের ঠিক সেকেন্ডে মুছে ফেলা নাও হতে পারে। দুই ডিভাইসের clock-ও আলাদা হতে পারে।
7. **QR pairing পরিচয়-প্রমাণ নয়:** QR-তে Host IP/Port ও Device তথ্য থাকে; বর্তমান QR flow নিজে cryptographic identity verification সম্পন্ন করে না।
8. **একটি Host session:** TCP Server implementation এক সময়ে একটি Active Peer session রাখে; নতুন Peer এলে আগের Active session বন্ধ হয়ে যেতে পারে। এটি Multi-client Chat Server নয়।
9. **File transfer সীমা:** Receiver 200 MB পর্যন্ত সীমা প্রয়োগ করে; বড় ফাইল, Interrupted transfer, disk-full এবং পুনরায় শুরু (resume) আলাদা করে পরীক্ষা করা প্রয়োজন।

### কোড ও CI পর্যবেক্ষণ

10. ZIP-এর `gradlew` ফাইলটি executable permission ছাড়া পাওয়া গেছে। GitHub Debug/Release workflow-তে `chmod +x ./gradlew` আছে; স্থানীয় Linux/macOS build-এর আগে `chmod +x` চালাতে হবে।
11. Workflow-তে SDK Manager, SDK Platform 36 ও Build Tools 36.0.0 ইনস্টল/যাচাই করা হয়। GitHub runner-এ এই ধাপগুলো সফল হয় কি না Actions log দিয়ে নিশ্চিত করতে হবে।
12. Release workflow স্থায়ী keystore Secrets ছাড়া সফল হবে না। Debug APK build-এর জন্য Release signing secrets প্রয়োজন নেই।
13. `DiscoveryService` ও `CallForegroundService`-এর Android 13/14+ notification এবং Foreground Service permission/runtime আচরণ বিভিন্ন Android নির্মাতার ডিভাইসে পরীক্ষা করা প্রয়োজন।

---

## ৭. এই ZIP-এ কী কী যাচাই করা হয়েছে

| পরীক্ষা | ফলাফল |
|---|---|
| ZIP archive integrity | সফল |
| Android XML ফাইল parse | সফল |
| GitHub Actions YAML parse | সফল |
| Kotlin source syntax pattern scan | Syntax-জাতীয় error pattern পাওয়া যায়নি; এটি পূর্ণ compile নয় |
| Android Gradle compile / Unit test | সম্পন্ন করা যায়নি |
| Debug APK তৈরি ও signature verification | সম্পন্ন করা যায়নি |
| দুই ডিভাইসে Audio/Video call | সম্পন্ন করা যায়নি |

Gradle build চালানোর চেষ্টা করা হয়েছিল, কিন্তু এই পরিবেশে `services.gradle.org` DNS/network access না থাকায় Gradle 8.11.1 ডাউনলোড হয়নি। তাই Android classpath-সহ Kotlin compile, KSP, Unit test বা APK build যাচাই করা সম্ভব হয়নি। **এই README-তে Build সফল হয়েছে বলে দাবি করা হচ্ছে না।** GitHub Actions-এ পূর্ণ build ও test সফল না হওয়া পর্যন্ত এই সংস্করণকে Release-ready বলা যাবে না।

---

## ৮. নিরাপদ ব্যবহারের পরামর্শ

- সংবেদনশীল বা গোপনীয় যোগাযোগের জন্য বর্তমান সংস্করণ ব্যবহার করবেন না, যতক্ষণ না Peer authentication ও Database encryption যোগ এবং Security review সম্পন্ন হয়।
- নিজের স্থায়ী Release keystore নিরাপদ Offline backup-এ রাখুন।
- `*.jks`, Password, Token বা GitHub Secret কখনো Git repository-তে Commit করবেন না।
- অজানা ডিভাইসের সঙ্গে QR/IP দিয়ে সংযোগ করবেন না।
- Android Permission কেবল প্রয়োজনীয় ফিচার ব্যবহারের সময় দিন।
- নতুন Android version-এ API/permission policy পরিবর্তন হতে পারে; প্রতিটি বড় OS update-এ Regression test চালান।

---

## ৯. Bug রিপোর্ট দেওয়ার নিয়ম

সমস্যা হলে নিচের তথ্যসহ Issue তৈরি করুন:

- ফোনের Model ও Android Version
- অ্যাপের Version (`3.5.1`)
- Host নাকি Client ডিভাইসে সমস্যা
- সমস্যাটি ঘটানোর ধাপ
- সম্পূর্ণ Error/Logcat বা GitHub Actions-এর Failed step log
- Audio/Video call হলে দুই ফোনের Call status এবং একই Wi-Fi/Hotspot-এ ছিল কি না

Password, Keystore, Access Token, ব্যক্তিগত মেসেজ বা সংবেদনশীল তথ্য Log/Screenshot-এ প্রকাশ করবেন না।

---

**শেষ কথা:** এই README সোর্স কোড ও এই পর্যালোচনায় পর্যবেক্ষণ করা অবস্থা অনুযায়ী লেখা। সফল CI Build, Unit Test এবং দুইটি বাস্তব Android ডিভাইসে সম্পূর্ণ Regression Test ছাড়া কোনো ফিচারকে শতভাগ কার্যকর বা পরীক্ষিত বলা যাবে না।
