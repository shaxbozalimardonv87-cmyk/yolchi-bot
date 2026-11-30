# Yolchi Bot — lokal tekshiruv hisoboti

Sana: 2026-11-08. Ushbu hisobot to‘liq backend, Userbot adapteri, Admin Bot, Mini App va deploy konfiguratsiyasiga tegishli. Real Telegram akkaunti, Telegram API, guruhlar yoki haqiqiy mijoz ma’lumotlari ishlatilmadi. Productionga chiqarilmadi.

## Kod va sinov doirasi

- Java 21, Spring Boot/Modulith, PostgreSQL/Flyway, Redis, TDLight adapteri, database/Kafka/RabbitMQ inbox, outbox publisher.
- React/TypeScript Mini App: 13 bo‘lim, owner/Super Admin/Admin/Moderator huquqlari, qo‘lda review, yo‘nalishlar, manbalar, jamoa, sozlamalar, qoidalar, navbat va audit.
- Docker production image, HTTPS proxy konfiguratsiyasi, Prometheus/Grafana, GPG backup va alohida bazaga restore.
- `RecoveryHarness`, `LocalHarness` va yuklama generatorlari test classpath’da. Production JAR ichida test login yoki fixture endpoint yo‘q.

## Tekshirilgan natijalar

| Tekshiruv | Natija | Dalil |
|---|---|---|
| Java avtomatik testlari | 99 test, 0 failure/error/skipped | `reports/application-tests.json`, `target-finaltest/surefire-reports` |
| Mini App brauzer testlari | 14/14 PASS, desktop/mobile, keyboard, to‘rt rol | `reports/ui-tests.json`, desktop/mobile PNG |
| Haqiqiy lokal HTTP transport | 6 Java test tarkibida: muvaffaqiyat, 429, 403, 5xx, noto‘g‘ri javob, o‘chirilgan real transport | `BotTransportTest` |
| Jarayonning to‘satdan o‘chishi | 100 admission tiklandi; replay 100 so‘rovligicha; 1 UNKNOWN va 99 pending, avtomatik noaniq retry yo‘q | `reports/application-crash.json` |
| Kafka adapteri | 100/100 event haqiqiy lokal broker orqali; DB drainer o‘chirilgan | `reports/application-broker-kafka.json` |
| RabbitMQ adapteri | 100/100 event haqiqiy lokal broker orqali; DB drainer o‘chirilgan | `reports/application-broker-rabbit.json` |
| Backup/restore + rad matnni yo‘qotish | GPG `pg_dump` → alohida `pg_restore`; 100 mijoz ochildi, keyin rad etilgan matn eski backupdan ochilmadi | `reports/application-restore-retention.json` |
| Production yig‘ilma | Backend + frontend Docker build; test klasslari yo‘q | `reports/packaged-artifact.json` |
| Lokal production API | PASS: HMAC login, replay rad, logout, 100 synthetic request, test endpoint yo‘q | `reports/packaged-smoke.json` |
| Production Mini App | PASS: haqiqiy lokal image/API bilan barcha 13 bo‘lim, 0 browser/server error | `reports/packaged-browser.json` |
| Monitoring | Prometheus `up=1`; Grafana DB OK; `yolchi` dashboard avtomatik yuklandi | `reports/monitoring.json` |
| HTTPS proxy | `caddy validate` PASS; sertifikat/domen productionda ishga tushirilmagan | `deploy/Caddyfile` |

Crash sinovida JVM `Runtime.halt` bilan haqiqatan to‘xtatildi. Restartda 90 soniyalik stale-send chegarasi fixture timestampini oldinga surish bilan tezlashtirildi; bu real 90 soniya kutildi degani emas. Bot API transporti sun’iy, Telegramga xabar yuborilmadi.

## Yuklama

Birinchi to‘liq aralash test: 360 000/360 000 terminal event, 36 000 request, 0 pending; 200.0004 event/s. Davomiylik 1801.17s. Shared hostda p50=0.0133s, p95=6.188s, p99=10.498s; sampled backlog maksimumi 2187. Bu **serial drainer bilan olingan bazaviy natija**; parallel drainerning yakuniy 30 daqiqalik natijasi alohida qayta o‘lchanadi.

Birinchi 100% mijoz stress testi integrity bo‘yicha o‘tdi (18 000/18 000), lekin 229.94/s bo‘lib 300/s tezlik mezonidan o‘tmadi. Bu natija yashirilmagan: `application-customers-before-parallel.json`. Shu sababli `Ingress` mustaqil chatlarni to‘rtta workerda ishlaydi, bir chatdagi eventlar esa ketma-ket qoladi. Konfiguratsiya: `YOLCHI_INGRESS_WORKERS=4` (1..12). Parallel versiyaning dastlabki qayta sinovi: 18 000/18 000, 292.72/s (300/s maqsadning 5% toleransida), p95=0.0615s, p99=0.0909s, maksimal sampled pending=19. Uzoq va burst sinovi shu versiyada qayta bajarilmoqda.

Yakuniy raqamlar quyidagi JSON hisobotlardan olinadi; tugamagan run PASS emas:

- `application-200-1800.json`: 100 mantiqiy chat, 200 event/s, 30 daqiqa.
- `application-300-60.json`: 300 event/s, 60 soniya.
- `application-customers-300-60.json`: barcha xabarlar mijoz bo‘lgan og‘irroq tarkib.
- `application-burst.json`: 200 → 300 → 200, 120 soniya; trafikning 80% eng band 10 chatga, 20% qolgan 90 chatga beriladi. Har chatning count/p95 ko‘rsatkichi qayd etiladi.
- `application-final-resources.jsonl`: CPU/RAM/disk kuzatuvlari.

Aralash tarkib: 70% aniq rad, 10% UNCERTAIN, 20% mijoz eventlari; mijoz eventlarining yarmi bir muallifning takrori. Shuning uchun 360 000 event uchun 36 000 mustaqil request kutiladi. Barcha-mijoz testida esa 18 000 mustaqil request kutiladi. Admission → classification/review/dedup → outbox saqlanishi o‘lchanadi; Telegramga rate-limited haqiqiy jo‘natish tezligi o‘lchanmaydi.

JSONdagi `processingLatencySeconds` — `received_at` va `completed_at` DB transaction timestamp’lari orasidagi farq. Bu asosan ledger/navbat kechikishi; oxirgi ishlov transactionining davomiyligi, commit va Telegram yetkazish vaqti bu percentillarga kirmaydi. Umumiy wall-clock submission/drain vaqti alohida o‘lchangan.

Indeksgacha 200/s diagnostik run davomida guruhning oldingi eventini tekshirish boshqa guruhlar navbatini skanerlayotgani aniqlandi. `V7` per-chat pending indekslari qo‘shildi, diagnostik run to‘xtatildi va yakuniy 30 daqiqalik test boshidan boshlandi. `application-pre-index-diagnostic.log` PASS dalili emas.

Yuklama Linux ARM64, Docker Desktop’ga taxminan 7.75 GiB RAM ajratilgan umumiy hostda bajarildi. Boshqa lokal konteynerlar va buildlar ham ishlagan; bular production server o‘lchami yoki ajratilgan benchmark mashinasini anglatmaydi. Vaqtinchalik navbat o‘sishi, yakuniy drain, p50/p95/p99 va per-chat natijalari JSONda saqlanadi.

## Talablarni kod bilan bog‘lash

| TZ | Implementatsiya va lokal qabul dalili |
|---|---|
| R01–R03 | Classifier, Pipeline, TDLight adapteri, AdminBot va Mini App; real MTProto login alohida tekshiriladi |
| R04–R09 | 100 mantiqiy manba, monitoring davrlari/OFF/ON, queued eventlar, source access holati; real a’zolik/reconnect hali tekshirilmagan |
| R10–R13 | Matn/forward/reply, DB-only kontekst, media metadatasini idempotent sanash; hech qanday caption/file download yo‘q |
| R14–R20 | Ikki tomonlama unique route, explicit manzil ustuvorligi, manba konteksti, district-parent, multipart, fallback, destination almashtirish |
| R21–R22 | 30 daqiqalik aniq chegara, turli mualliflar, unknown forward, replay va per-chat tartib testlari |
| R23–R27 | Kuzatilgan revisionlar, 60s edit coalescing, asl destination, cosmetic edit suppress, cancellation va source delete holatlari |
| R28–R32 | Original matn/Unicode split, durable outbox, lokal rate/429/permission, partial send, UNKNOWN va qo‘lda CAS resolution |
| R33–R35 | Admin review, moderator belgi, parallel qaror, uncertain saqlash, rad etilgan payload kalitini yo‘qotish va restore testi |
| R36–R39 | Owner-only Super Admin boshqaruvi, destination grant, session revocation, alert recipientlari, Telegram HMAC/expiry/replay va UI rol tekshiruvlari |
| R40–R42 | Docker/JDK21/PG/Redis, OpenAPI, lokal brokerlar, crash/replay, yuklama va monitoring |
| R43 | Sun’iy qoidalar validatsiyasi bor; real precision/recall foizi o‘ylab topilmagan |

## Lokal testdan tashqarida qoladigan tekshiruvlar

1. Real Telegram login, source membership, forward/profile/link huquqlari, guruh migratsiyasi, FLOOD_WAIT, offline edit/delete recovery va haqiqiy outbound limitlari. 100 real guruh sinovdan o‘tmadi.
2. Vakillik qiladigan ruxsatli o‘zbek/rus matnlar korpusi va filtr precision/recall mezoni. Murakkab yoki noaniq matn admin tekshiruviga tushadi; AI kelajak rejasi.
3. Hosting, domen/TLS, huquqiy/rozilik tartibi, retention va RPO/RTO. Lokal snapshotdan kalit o‘chirilishi SSD yoki tashqi backup/TDLib xotirasidagi fizik o‘chirishga teng emas.
4. Kafka/RabbitMQ’ning production HA va yakuniy taqqoslama benchmark qarori. Joriy default — PostgreSQL durable inbox/outbox; ikkala broker adapteri ishlaydi, tanlov qaytariladigan.

Bu chegaralar qolgan kod yozishga ruxsat so‘rash emas; lokal testlar isbotlay olmaydigan tashqi shartlar. Kodning yozilgani productionda barcha xulq 100% kafolatlanganini anglatmaydi.

## Qayta bajarish

`bash scripts/local-tests.sh unit`, `ui`, `load` yoki `all`. Qisqa yuklama to‘plami: `short-load`. Script faqat nomlangan sintetik test bazalarini tozalaydi. Ikkala Telegram network switch `false`; brauzer testlari tashqi so‘rovlarni to‘sadi. To‘liq yuklama ketma-ket bajariladi, chunki testlar o‘zining bitta load bazasidan foydalanadi.

## 2026-11-09: yakuniy o‘lchovlar

- 200/s × 30 daqiqa: **360 000/360 000**, navbatda 0, maksimal o‘lchangan navbat 11, yaxlitlik va tezlik PASS.
- 300/s × 60 soniya, aralash tarkib: **18 000/18 000**, navbatda 0, PASS.
- 200 → 300 → 200 va notekis 100 chat: **30 000/30 000**, navbatda 0, PASS; 80% trafik eng band 10 chatga berilgan, maksimal o‘lchangan navbat 4.
- 100% mijoz bo‘lgan og‘ir profilning avvalgi yakuniy urinishida **18 000/18 000** saqlangan, lekin 273.77/s bo‘lganligi sababli tezlik mezoni FAIL. Bu avvalgi 292.72/s PASS natijasiga qaramay kafolatlangan quvvat emas. Dalil: `reports/application-customers-parallel-failed.json`.

Bu sinovlarda chiqish faqat lokal outboxgacha tekshirildi; Telegram API’dan real yuborish tezligi yoki real guruhlar sinovdan o‘tmagan.

- Og‘ir profil qayta sinovi: 18 000/18 000 hodisa, yo‘qotish yo‘q, ammo **260.72/s — tezlik mezoni FAIL** (`reports/application-customers-retry.json`). Barcha-mijoz sharoitida 300/s barqaror ishlashi isbotlanmagan.
