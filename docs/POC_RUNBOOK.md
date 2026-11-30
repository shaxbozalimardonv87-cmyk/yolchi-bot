# Phase 1 lokal PoC — ishga tushirish

Bu ishlaydigan **sinov dasturi**, tayyor Telegram mahsuloti emas. Hozirgi oqim faqat generator yaratgan sun’iy matnlarni PostgreSQL → Kafka/RabbitMQ → qoidaviy fixture → dedup → sinov outbox orqali o‘tkazadi. Outbox Telegram’ga ulanmagan.

## Muhit

- Docker Compose va internet (dastlab dependency/image yuklash uchun).
- Runner image: `maven:3.9.9-eclipse-temurin-21`, amalda Java 21.0.7 Linux ARM64 bilan tekshirildi. Production JDK/image xavfsizlik yangilanishlari alohida tanlanadi.
- Spring Boot 3.5.16; PostgreSQL 17; Kafka 4.4.0; RabbitMQ 4.4 oilasi.
- TDLight Java BOM: `3.5.9+td.1.8.68`; lokal native classifier: `linux_arm64_gnu_ssl3`.
- Spring Modulith bilan to‘liq mahsulot modul arxitekturasi Phase 2’da. PoC modullari oddiy Java paketlari bilan ajratilgan.

PoC alohida `yolchi-poc` Compose loyihasi va nomlangan volume’lardan foydalanadi. Portlar faqat `127.0.0.1`: PostgreSQL 55433, Kafka 59092, RabbitMQ 55673, management 55674. Boshqa taxi/LIMS konteynerlari ishlatilmaydi.

## Asosiy buyruqlar

Loyiha ildizida:

```bash
bash scripts/poc.sh up
bash scripts/poc.sh test
bash scripts/poc.sh bench --broker=kafka --rate=100 --duration=10 --report=reports/kafka-smoke.json
bash scripts/poc.sh bench --broker=rabbit --rate=100 --duration=10 --report=reports/rabbit-smoke.json
```

`test` — Java 21 kompilyatsiyasi, unit va haqiqiy lokal PostgreSQL/Kafka/RabbitMQ integratsiya testlari. Docker xizmatlari oldin yoqilgan bo‘lishi kerak. Host’da JDK 21 bo‘lsa, `mvn test` faqat Docker’ga bog‘liq bo‘lmagan testlarni bajaradi; integratsiya testlari `POC_INTEGRATION=true` bilan yoqiladi. O‘tkazib yuborilgan testlar bajarildi deb hisoblanmaydi.

Kelishilgan to‘liq yuklama:

```bash
bash scripts/poc.sh full
```

Bu Kafka va RabbitMQ’ni **ketma-ket** sinaydi. Har birida:

1. 200 msg/s × 1800 sekund: 360 000 event.
2. 300 msg/s × 60 sekund: 18 000 event.
3. 100% mijoz fixture’i bilan 300 msg/s × 60 sekund.
4. 200 msg/s 30 sekund → 300 msg/s 60 sekund → 200 msg/s 30 sekund: 30 000 event.

Aralash fixture: 70% rad etiladigan, 10% noaniq, 20% mijoz eventlari; mijoz eventlari bir xil odamning ikki manbadagi juftlari bo‘lgani uchun mustaqil requestlar 10%. Bu ulushlar haqiqiy Telegram trafik statistikasi emas. 100 ta mantiqiy chat ishlatiladi, haqiqiy guruhlar yaratilmaydi.

Generator vaqt bo‘yicha paced; sekinlashsa hisobotda haqiqiy submission rate ko‘rinadi. `loadSchedulePassed` maksimal 5% vaqt og‘ishi + 1 sekundni qabul qiluvchi **PoC scheduling toleransi**, yangi mahsulot SLA’si emas. Faqat event soniga qarab throughput o‘tdi deyilmaydi.

## Natijalar

Har run `reports/*.json` yaratadi: run ID, broker konfiguratsiyasi, so‘ralgan tezlik/davomiylik, haqiqiy vaqt, qabul/tasdiq/processing soni, request/outbox soni, qolgan payload, p50/p95/p99 latency va har 30 sekunddagi queue holati. Latency 60 sekunddan oshsa overflow alohida ko‘rsatiladi.

`integrityPassed` qabul qilingan barcha hodisalarning durable/terminal holatini tekshiradi. `fixtureOraclePassed` mustaqil generator kutilmasi bilan request/review/toifa sonlarini solishtiradi. SQL unique constraints va replay testlari ichki takroriy e’lon yaratishni tekshiradi. Bu real Telegram yetkazilishida exactly-once kafolati emas.

Raw hisobotlar Git’dan chiqarilgan. Tekshirilgan agregat xulosalar [Phase 1 hisobotida](POC_REPORT.md) yuritiladi. Real xabar matnlari va credential hisobotga qo‘shilmaydi.

## Crash/recovery diagnostikasi

Run ID saqlangan bo‘lsa, uning DB’da saqlangan lekin brokerda tasdiqlanmagan reference’larini qayta chiqarish va qolgan consumer ishini tugatish:

```bash
bash scripts/poc.sh bench --broker=kafka --run-id=RUN_UUID --recover=true --report=reports/recovery.json
```

`RUN_UUID` haqiqiy avvalgi UUID bilan almashtiriladi. Shu run uchun avvalgi consumer to‘xtatilgan bo‘lishi kerak. Yangi yuklamani eski run ID bilan boshlamang. Recovery rejimi generatorning to‘liq kutilma to‘plamini bilmaydi; u **DB’da durable qabul qilinganlar** chegarasini tekshiradi. Telegram yoki producer yetkazmagan xabarlar haqida da’vo qilmaydi.

Checkpoint `observed_seq` tartibi bilan yuradi; Telegram message ID’lari ataylab katta bo‘shliqli. Brokerga faqat event UUID va partition uchun chat ID chiqadi, matn chiqmaydi. DB commitdan keyin broker tasdig‘i yo‘qolish holati ikkala brokerda test qilingan. Bitta broker node’i quorum/replica HA yoki disk quvvati uzilishiga dalil emas.

## TDLight native tekshiruvi

```bash
bash scripts/poc.sh native
```

Bu faqat native kutubxonani Java 21’da yuklaydi; login, guruhga qo‘shilish yoki xabar yuborish yo‘q. ARM64 native dependency alohida `tdlight` profilida; oddiy unit test unga bog‘liq emas. AMD64 muhitda `-Dtdlight.native=linux_amd64_gnu_ssl3` kerak. `target-native` oddiy benchmark JAR’idan ajratilgan.

## Keyin real test akkaunti tayyor bo‘lganda

Hozir foydalanuvchi real akkaunt/guruhlar tayyor emasligini bildirgan. Live kuzatuv bajarilmadi.

`.env.example`ni lokal `.env`ga nusxalab, ruxsatli test credential va **faqat test manba chat ID’lari** kiritiladi. `.env` Git’dan chiqarilgan. `POC_MONITORING_STARTED_AT` UTC ISO-8601 bo‘lishi kerak. `.local` sessiya papkasi sir hisoblanadi.

Faqat tayyor bo‘lgach `POC_REAL_TELEGRAM=true` bilan interaktiv terminalda:

```bash
bash scripts/poc.sh observe
```

Probe o‘qish uchun: yangi matn/media/forward, ko‘rilgan xabarning content/delete update’i va connection o‘zgarishlarini **son** sifatida chiqaradi. Matn loglanmaydi, tarix so‘ralmaydi, xabar yuborilmaydi. Ko‘pi bilan 50 000 ko‘rilgan message key; chegaraga yetsa counter bilan ochiq ko‘rsatiladi. To‘liq durable Telegram recovery adapteri hali shu probe bilan isbotlanmagan. Message/file/chat DB’lari o‘chirilgan sozlama bilan boshlanganining o‘zi session/cache/backuplardagi retention to‘liq isboti emas.

Actual process-kill tekshiruvi: `bash scripts/crash-check.sh`. U faqat o‘zi yaratgan `yolchi-poc-crash-*` test konteynerlarini SIGKILL bilan to‘xtatib, DB commitdan va broker confirmdan keyingi tiklanishni ikkala brokerda tekshiradi.

## Retention chegarasi

Dastlabki tajribada SQL `UPDATE ... payload=NULL` eski matnning WAL nusxasini olib tashlamasligi sun’iy marker bilan aniqlandi. Shu sabab hozir aniq non-request matni va sender ID SQL’ga kirishdan oldin tashlanadi; faqat matnsiz event/category/checkpoint metama’lumoti durable saqlanadi. Yangi yo‘l alohida test bilan tekshirilgan. Mijoz va UNCERTAIN matni saqlanadi; brokerga raw matn chiqmaydi. Keyin admin rad etadigan UNCERTAIN uchun eski WAL/backup nusxalarini yo‘qotish hamda TDLib cache retentioni bo‘yicha **G04 hali yopilmagan**. Shu sabab bu storage modeli real manba xabarlarini ommaviy yig‘ishga tayyor deb hisoblanmaydi. Retention yechimi tuzatilmaguncha lokal pipeline faqat synthetic fixture uchun.

## To‘xtatish

```bash
bash scripts/poc.sh stop
```

Faqat Yolchi PoC xizmatlarini to‘xtatadi, volume va hisobotni saqlaydi. Boshqa loyihalarga ta’sir qilmaydi. `down -v` avtomatik bajarilmaydi.

## Rasmiy manbalar

- [TDLight Java](https://github.com/tdlight-team/tdlight-java) — dependency/native va LGPL-3.0 shartlarini mahsulot chiqarishda hisobga olish.
- [Kafka quickstart](https://kafka.apache.org/quickstart/) — lokal broker muhiti.
- [RabbitMQ confirms](https://www.rabbitmq.com/docs/confirms) — publisher confirm va consumer ack ikki alohida tasdiq ekanligi.
- [Spring Boot talablari](https://docs.spring.io/spring-boot/system-requirements.html) — qo‘llab-quvvatlanadigan Java/build muhitlari; tanlangan 3.5.16 dependency pin’i `pom.xml`da.
