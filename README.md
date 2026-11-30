# Yolchi Bot

Telegram taksi guruhlaridagi yangi matnli xabarlardan **taksi izlayotgan mijoz so‘rovlarini** ajratib, mos haydovchilar guruhlariga yuboradigan tizim.

**Holat (2026-11-08):** backend, TDLight Userbot adapteri, Admin Bot, Mini App, migratsiyalar va Docker deploy kodi yozilgan. Lokal funksional, brauzer, crash/restart va backup/restore sinovlari bajarildi; 100% mijozli eng og‘ir yuklamada 300/s tezlik mezoni o‘tmadi; aniq natijalar [lokal sinov hisobotida](docs/LOCAL_TEST_REPORT.md). Real Telegram ishlatilmagan va production ishga tushirilmagan.

## Hujjatlar

- [To‘liq ilovaning lokal sinovlari va chegaralari](docs/LOCAL_TEST_REPORT.md)
- [OpenAPI kontrakti](docs/openapi.json)

- [To‘liq botni ishga tushirish va API yo‘riqnomasi](docs/BOT_RUNBOOK.md)

- [PoC ishga tushirish buyruqlari](docs/POC_RUNBOOK.md)
- [PoC bajarilgan ish va sinov natijalari](docs/POC_REPORT.md)

- [TZ 3.0 — funksiyalar, rollar va texnik talablar](docs/TZ.md)
- [Sinov va ishlab chiqish rejasi](docs/IMPLEMENTATION_PLAN.md)
- [Qarorlar, eski talablar o‘zgarishi va ochiq texnik masalalar](docs/DECISIONS.md)

## Asosiy kelishuvlar

- Bitta tizim: egasi va uning jamoasi boshqaradi. Haydovchilar Telegram guruhlaridan foydalanadi. Alohida mijoz tashkilotlar uchun xizmat yo‘q.
- Userbot manba guruhlarni o‘qiydi; Bot API haydovchilar guruhlariga yuboradi. Boshqaruv Telegram Admin Bot ichidagi Mini App orqali.
- Maqsad — 100 ta manba guruhga mos arxitektura. Real sinov mavjud oz sonli test guruhlarida; bu 100 guruh amalda tekshirilganini anglatmaydi.
- Backend sinovi: 200 xabar/sekund — 30 daqiqa; 300 xabar/sekund — 1 daqiqa. Bu kiruvchi xabarlarni qayta ishlash, Telegram’ga shu tezlikda yuborish va’dasi emas.
- Barcha so‘rovlar tushadigan umumiy guruh yo‘q. Toshkent ↔ Samarqand kabi har bir ikki tomonlama yo‘nalishga bitta haydovchilar guruhi biriktiriladi.
- Mos yo‘nalish guruhi topilmagan so‘rovlar bitta sozlanadigan zaxira guruhiga yuboriladi. Yo‘nalish guruhi keyin qo‘shilsa, zaxiradagi eski e’lonlar ko‘chirilmaydi.
- Xabardagi aniq yo‘nalish ustun. Manzil yetishmasa manba guruhga biriktirilgan yo‘nalishdan foydalaniladi; noma’lum jo‘nash tomoni o‘ylab topilmaydi.
- Bir xabardagi bir nechta mustaqil yo‘nalish alohida so‘rovlarga ajratiladi.
- Bir mijozning bir xil so‘rovlari birinchi so‘rovdan boshlab 30 daqiqa ichida birlashtiriladi. Turli odamlar va boshqa safarlar birlashtirilmaydi.
- Noaniq xabarlar admin qarorigacha saqlanadi. Admin yoki Super Admin «Mijoz» desa — odatdagi tekshiruvlardan keyin yuboriladi; «Mijoz emas» desa — tizimdan o‘chiriladi. Moderator faqat belgi qo‘yadi.
- Keraksiz deb aniq ajratilgan matnlar darhol tashlanadi; vaqtinchalik nusxalar ko‘pi bilan 5 daqiqada o‘chiriladi. Telegram manbasidagi asl xabar o‘chirilmaydi.
- Monitoring qo‘lda qayta yoqilganda faqat yangi xabarlar olinadi. Oldingi yuborish navbati davom etadi. Texnik uzilishlarda faol monitoring davridagi xabarlar imkon qadar tiklanadi.
- «Mashina topdim / kerak emas» xabarlari e’lon qilinmaydi. Asl so‘rov shunday tahrirlansa, hali yuborilmagan e’lonlar bekor qilinadi; yuborilganlari qoladi, bekor qilish bildirishnomasi chiqarilmaydi.
- So‘rovning barcha manba nusxalari o‘chirilsa, hali yuborilmagan e’lonlar navbatdan olinadi. Yetkazilgan e’lonlar guruhda qoladi.
- Limit yoki yozish huquqi muammosida o‘sha guruh navbati saqlanadi. Huquq yo‘qolishi zaxiraga avtomatik ko‘chirishga sabab bo‘lmaydi. Boshqa guruhlar ishlashda davom etadi.
- Yo‘nalishning mavjud guruhi almashtirilsa, yangi va hali yuborilmagan so‘rovlar yangi guruhga ketadi; yetkazilganlar takror yuborilmaydi.
- Tizim ogohlantirishlari Super Adminlarga shaxsiy bot chatida boradi. Super Admin tayinlash va olib tashlash faqat tizim egasiga tegishli.

## Texnologiyalar

Java 21 LTS, Spring Boot + Spring Modulith, PostgreSQL, Redis, React + TypeScript, Docker, Prometheus + Grafana. TDLight-Java birinchi PoC nomzodi. Kafka va RabbitMQ bir xil sinovdan o‘tkazilgach broker tanlanadi. Aniq kutubxona versiyalari PoC’da tekshirilib qayd etiladi.

## Kelajak rejasi

AI faqat qoidaviy filtr ishonchli ajrata olmagan xabarlar uchun keyin qo‘shiladi. Hozir ularni admin tekshiradi. AI aniqligi, ma’lumotdan foydalanish shartlari, narxi va avtomatik yuborish vakolati alohida baholanadi. AI xatosiz deb hisoblanmaydi; avtomatik o‘zini o‘qitish yo‘q.

«Mijozni oldim» tugmasi, unga bog‘liq 2 soatlik qoida, umumiy tarqatish guruhi, media/OCR/ovoz tahlili va tashqi jamoalar uchun alohida xizmat joriy versiyaga kirmaydi.

## Lokal testlar

Docker va Node 22 bilan `bash scripts/local-tests.sh all`. Faqat qismlar: `unit`, `ui`, `load`. UI uchun Google Chrome kerak. Testlar alohida sintetik bazalardan foydalanadi; ikkala Telegram ulanishi o‘chirilgan. Load to‘plami kamida 34 daqiqa davom etadi. Natijalar `target-finaltest/surefire-reports` va `reports/` ichida.

## Ishni boshlash

To‘liq bot: `docs/BOT_RUNBOOK.md`, `.env.bot` va `scripts/bot.sh`. PoC alohida: `bash scripts/poc.sh up`, keyin `bash scripts/poc.sh test`. Uzoq sinovlar: `bash scripts/poc.sh full`. Real Telegram uchun token, telefon kodi va sessiyalar hujjatlarga yoki Git’ga yozilmaydi. Tafsilotlar runbook’da.
