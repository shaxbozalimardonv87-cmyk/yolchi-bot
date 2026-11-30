# Phase 1 PoC — ish holati

Sana: 2026-11-07. Holat: **lokal sinovlar davom etmoqda; Phase 1 to‘liq yopilmagan**.

## Hozir tekshirilgan

- Java 21.0.7 Linux ARM64’da Spring Boot PoC kompilyatsiya bo‘ldi.
- 30 ta avtomatik test: 16 ta core/schedule, 12 ta PostgreSQL pipeline, 2 ta haqiqiy broker reconnect testi — PASS, skipped 0.
- TDLight `3.5.9+td.1.8.68`, `linux_arm64_gnu_ssl3` native init — PASS. Bu Telegram login tekshirildi degani emas.
- Dastlabki Kafka 100 msg/s × 10s smoke o‘tdi. Keyin retention yo‘li yaxshilandi; oldingi 10 daqiqalik yuklama diagnostik run’i ataylab to‘xtatildi va 30 daqiqalik PASS sifatida hisoblanmaydi.
- 4 ta haqiqiy process-kill/recovery sinovi (Kafka/RabbitMQ × DB/broker confirmdan keyin): har birida 3/3 durable event tiklandi, bitta mijoz uchun bitta outbox yaratildi.
- Dastlabki `payload=NULL` yo‘lida sun’iy marker WAL’da qolgani aniqlandi. Yangi kod aniq non-request matni va sender ID’ni SQL’ga kiritmaydi.
- Uzoq yuklama sinovlari ishga tushirilgan; yakuniy natijalar tugagach shu yerda qayd qilinadi.

## Ochiq qolgan

- Real Telegram A/B/C/D holatlari: akkaunt va test guruhlari tayyor emas; foydalanuvchi lokal sinovlarni davom ettirishni tanlagan.
- G04: avtomatik aniq non-request oldindan tashlanadi. Keyinchalik rad etiladigan UNCERTAIN matnining WAL/backup nusxalari va TDLib keshini tozalash hali isbotlanmagan.
- Filtr faqat kichik deterministic fixture; ishlab chiqarish lug‘ati, barcha hududlar, multi-route extraction va precision/recall bahosi Phase 4’ga tegishli.
- Haqiqiy Bot API yuborish/retry/permission/alert integratsiyasi yo‘q; lokal policy sinovlari uning o‘rniga real PASS deb yozilmaydi.
- Brokerlardan biri hali yakuniy tanlanmagan. Bitta lokal node va shared Docker host natijasi production HA/server o‘lchami emas.

To‘liq ishga tushirish tartibi: [POC runbook](POC_RUNBOOK.md).

## Foydalanuvchi so‘roviga ko‘ra to‘xtatish

2026-11-07: Kafka uzun benchmark `609cb9c7-0bc6-442f-bb59-645daf8d4c51` kodni avval to‘liq yozish ko‘rsatmasidan so‘ng to‘xtatildi. 30 daqiqalik E02 tugamagan; PASS emas. `yolchi-poc-benchmark` endi ishlamayapti. Oldingi 30 ta PoC test natijasi yangi butun bot kodiga tegishli emas. Yangi implementatsiya testlari hali bajarilmagan.

## 2026-11-08: yangi to‘liq ilova

Yuqoridagi natijalar tarixiy PoC qatlamiga tegishli. Yangi backend/Mini App, shifrlangan inbox/outbox, process-crash va backup/restore natijalari [to‘liq ilovaning lokal hisobotida](LOCAL_TEST_REPORT.md). Ushbu eski PoC hisoboti yangi natijalarning o‘rnini bosmaydi.
