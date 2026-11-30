# Yolchi Bot — sinov va ishlab chiqish rejasi

TZ: [3.0](TZ.md). Ushbu fayl sinov rejasi; bajarilgan testlar va ularning chegaralari [PoC hisobotida](POC_REPORT.md) alohida qayd etiladi.

## 1. Boshlash chegarasi

Egasi 2026-11-07 kuni **Phase 1 PoC** kodini boshlashga ruxsat berdi. Real test akkaunti/guruhlar tayyor bo‘lmagani uchun lokal sinovlar boshlandi. Bu ruxsat production’ga joylashtirish yoki real manba tarixini yig‘ish degani emas.

PoC’ning vazifasi — Telegram integratsiyasi, bardoshli qabul, retention va broker imkoniyatini isbotlash. Keyingi fazalar uning natijalaridan foydalanadi. Tekshirib bo‘lmaydigan narsalar «o‘tdi» deb yozilmaydi.

### Ish boshlashda kerak bo‘ladigan kirishlar

- Tizim egasining Telegram user ID’si; xavfsiz boshlang‘ich owner konfiguratsiyasi.
- Bitta ajratilgan va egasi ruxsat bergan Userbot akkaunti; API credential/session xavfsiz lokal konfiguratsiyada.
- Test Bot API tokeni va owner/Super Admin tomonidan bot bilan boshlangan shaxsiy chatlar.
- Mavjud imkoniyatga mos oz sonli test manba/natija guruhlari, ikki tomonlama yo‘nalish va bitta zaxira misoli.
- Ruxsatli/sun’iy test xabarlari; kuzatilgan haqiqiy hodisalar uchun solishtirish ro‘yxati.
- OS/CPU/RAM/disk va kutubxona versiyalarini hisobotda qayd qilish.

Telefon kodi, ikki bosqichli parol va sessiya fayllari chat/README/Git orqali yig‘ilmaydi. Haqiqiy 100 guruh mavjudligi PoC boshlash sharti emas.

## 2. Sinov qatlamlari

| Qatlam | Nima isbotlanadi | Nima isbotlanmaydi |
|---|---|---|
| Real Telegram, kichik test guruhlari | Login, yangi matn, reply/forward/edit/delete, reconnect, access, real yuborish | 100 real guruh yoki 200–300 msg/s Telegram kirishi |
| 100 mantiqiy chat bilan synthetic backend | Ichki throughput, adolatli processing, queue, DB, dedup, retention | Telegram akkaunti real guruhlar limiti |
| Xato kiritilgan integratsiya | Crash/restart, out-of-order ack, broker/DB uzilishi, send natijasi noaniqligi | Telegram barcha tarixiy tahrirni qaytarishi |
| Belgilangan matn to‘plami | Mijoz/haydovchi ajratish va hudud qoidalari | Vakilligi isbotlanmagan to‘plamdan production aniqligi |

## 3. Phase 1: beshta ish yo‘nalishi

### A. TDLight-Java va real kiruvchi xabarlar

| ID | Sinov | Muvaffaqiyat mezoni |
|---|---|---|
| A01 | JDK 21, native kutubxona, login, restart | Tanlangan muhitda ulanish qayta ishlaydi; sirlar logda yo‘q |
| A02 | Admin bo‘lmagan Userbot bilan yangi matn | Ruxsatli har test xabari manba ID va muallif ma’lumoti bilan keladi |
| A03 | Forward/reply va yashirilgan muallif | Asl muallif uydirilmaydi; mavjud DB konteksti ishlaydi, tarix so‘ralmaydi |
| A04 | Tahrir va delete eventlari | Olingan eventlar original ID/revision bilan bog‘lanadi; mavjud emasligi limitation sifatida qayd qilinadi |
| A05 | Media va caption | V1 tasnif/yuborishga kirmaydi; alohida matnsiz hisoblagich bor |
| A06 | Uzluksiz real kuzatuv | Belgilangan test xabarlari bilan received ledger solishtiriladi; uzilishlar yashirilmaydi |
| A07 | Akkaunt/access xatosi | Guruh/session holati aniq; retry nazorati va Super Admin ogohlantirishi bor |
| A08 | TDLight alternativaga ehtiyoj | Hisobotda nomzod PASS/FAIL/LIMITED, dalil va versiya bor; alternativaga o‘tish sababi yoziladi |

A06 davomiyligi uchun texnik boshlang‘ich taklif — imkon bo‘lsa 24 soat, 72 soatlik kuzatuv qo‘shimcha barqarorlik o‘lchovi. Bu raqamlar foydalanuvchi tasdiqlagan 200/300 msg/s sinovining o‘rnini bosmaydi.

### B. Monitoring davrlari va guruhlar

| ID | Sinov | Muvaffaqiyat mezoni |
|---|---|---|
| B01 | Monitoringdan oldingi va keyingi matn | Oldingisi import qilinmaydi, keyingisi olinadi |
| B02 | Qo‘lda OFF → ON | OFF oralig‘i tashlab ketiladi; ON dan yangi xabar; eski outbound navbat davom etadi |
| B03 | Bir necha OFF/ON va keyin restart | Faol davrlar to‘g‘ri qo‘llanadi, o‘chirilgan davr recovery orqali qaytmaydi |
| B04 | Guruhdan chiqarish/qayta kirish/migratsiya | Access holati va guruh identifikatsiyasi nazorat qilinadi; tarix qayta tarqalmaydi |
| B05 | 100 mantiqiy chatning turli yuklamasi | Har chat natijasi alohida hisoblangan; band chatlar boshqa chatlarni cheksiz och qoldirmaydi |
| B06 | Kelajakdagi account assignment modeli | Bir manbaga bir vaqtda ikkita faol listener egasi bo‘lmaydi; ko‘p akkaunt avtomatik ishga tushmaydi |

Real sinovda nechta guruh ishlatilgani aniq yoziladi. 100 guruhga CPU/RAM taxmini o‘lchangan fakt emas. Eng band 10 ta mantiqiy chat va qolganlar uchun latency/lag taqsimoti beriladi; «sezilarli farq yo‘q» kabi o‘lchovsiz baho yozilmaydi.

### C. Recovery, checkpoint va retention

| ID | Sinov | Muvaffaqiyat mezoni |
|---|---|---|
| C01 | Tarmoq uzilib yangi xabar kelishi | Faol davrdagi Telegram qaytara olgan xabarlar tiklanadi; solishtirma ro‘yxat va gap hisoboti bor |
| C02 | Durable qabuldan oldin/keyin process kill | Tasdiqlangan hodisa izsiz yo‘qolmaydi; qaytgan event yangi e’lon yaratmaydi |
| C03 | Broker ack’lari ataylab teskari kelishi | Kechroq ack oldingi tasdiqlanmagan eventni checkpoint ortida qoldirmaydi |
| C04 | Message ID’larda bo‘shliqlar | Haqiqiy bo‘lmagan ketma-ket raqamlar kutilmaydi; observed ledger tartibi saqlanadi |
| C05 | Offline paytda bir xabarni bir necha tahrirlash | Qaysi revisionlar tiklangani ko‘rsatiladi; barcha edit tarixi kafolatlanmaydi |
| C06 | Offline delete | Aniqlangan/aniqlanmagan holat va Telegram cheklovi qayd etiladi |
| C07 | DB/broker uzilishi va qaytishi | Backpressure va durable recovery ishlaydi; tasdiqlanmagan qabul yashirilmaydi |
| C08 | Non-request tozalash | Terminal qarordan keyin darhol o‘chirish, qolgan vaqtinchalik matn ≤5 daqiqa; barcha storage qatlamlari tekshiriladi |
| C09 | UNCERTAIN va mijozni tozalashdan himoya | Kutilayotgan review va saqlanadigan mijoz matni non-request purge’ga tushmaydi; reject esa tozalanadi |
| C10 | Backup/restore va eski reply | O‘chirilishi kerak bo‘lgan matn tiklanib qolmaydi; yo‘q reply konteksti uchun Telegram tarixiga murojaat bo‘lmaydi |

C08 TDLib cache, broker, vaqtinchalik ombor, WAL/backup, Redis, DLQ va log nusxalarini ham hisobga oladi. Tozalashni ta’minlab bo‘lmaydigan komponent mavjud bo‘lsa **G04 yopilmagan** deb yoziladi; talab o‘zicha uzaytirilmaydi.

### D. Telegram’ga yuborish va holatlar

| ID | Sinov | Muvaffaqiyat mezoni |
|---|---|---|
| D01 | Bitta guruh rate limit | Rate limiter va haqiqiy kutish javobiga rioya qilinadi; kutish/latency ko‘rinadi |
| D02 | Bir nechta guruh va bot umumiy tezligi | Per-group va bot-wide navbatlar alohida o‘lchanadi; umumiy limit yo‘q deb olinmaydi |
| D03 | Bitta guruh huquqi yo‘qolishi | O‘sha navbat saqlanadi; zaxiraga ketmaydi; qolgan guruhlar ishlaydi; huquq tiklangach davom etadi |
| D04 | Bot javobi noaniq/timeout/process kill | Yetkazish `UNKNOWN` ko‘rinadi; avtomatik duplicate yoki soxta SENT yo‘q |
| D05 | Uzun matn va qisman yetkazilish | Original matn qismlar bo‘yicha aynan tiklanadi; faqat qolgan aniq yuborilmagan qismlar yuboriladi |
| D06 | 60 soniyada ko‘p edit | Saqlashga ruxsatli revisionlar bor, jamlangan update faqat asl destinationlarga |
| D07 | Navbatdagi request bekor qiluvchi tahrir | Hali yuborilmagani bekor; oldin yetgani qoladi; cancel bildirishnomasi yo‘q |
| D08 | Destination almashtirish | Yangi va PENDING yozuvlar yangi guruhga; SENT takrorlanmaydi; in-flight/UNKNOWN nazoratli |
| D09 | Super Admin ogohlantirishi | Faqat vakolatli qabul qiluvchilar, takrorlar jamlangan, recovery xabari va chatga yetmaslik holati ko‘rinadi |

Real Telegram’da ataylab haddan ortiq flood yuborilmaydi. Xavfsiz kichik test va sun’iy `retry_after`/permission/timeout javoblari birga ishlatiladi; real kuzatuv va simulyatsiya natijasi ajratiladi. O‘lchanmagan yuqori limit taxmin bo‘lib qoladi. 75% ehtiyot chegarasi split/edit/burstni hisobga olib per-group va bot-wide budjetlarga qo‘llanadi.

### E. Backend yuklama va broker tanlovi

Kafka va RabbitMQ bir xil mashina, bir xil xabarlar, bir xil durability va bir xil worker/DB chegaralarida tekshiriladi. Broker almashtirish uchun adapter kontrakti saqlanadi. Yaxshi natija chiqishi uchun brokerlardan birida durability o‘chirib qo‘yilmaydi.

| ID | Sinov | Muvaffaqiyat mezoni |
|---|---|---|
| E01 | 100 msg/s tayyorlov | Generator, sanash va pipeline nazorati to‘g‘ri |
| E02 | 200 msg/s, 30 daqiqa | 360 000 hodisa kelib chiqishi hisoblangan; qabul qilingan hodisa yo‘qolishi va ichki takroriy e’lon nol |
| E03 | 300 msg/s, 1 daqiqa | 18 000 hodisa hisoblangan; izsiz loss yo‘q; navbat/resurs o‘sishi o‘lchangan |
| E04 | 200 → 300 → 200 | Burst tugagach navbat kamayishi o‘lchangan; pasaymasa imkoniyat yetishmovchiligi ochiq qayd etilgan |
| E05 | Bir xil matnni turli odamlar/takrorlar | Biznes dublikatlar to‘g‘ri, turli odamlar noto‘g‘ri birlashtirilmagan |
| E06 | Restart/replay/out-of-order ack | R41 va C02–C04 invariantlari ikkala brokerda saqlangan |
| E07 | Non-request ko‘p va mijoz ko‘p tarkiblar | Har tarkibning haqiqiy toifalar ulushi, payload hajmi, saqlash va queue natijasi yozilgan |
| E08 | Broker tanlash hisoboti | Throughput, p95/p99, CPU/RAM/disk, recovery, retention mosligi va operatsion murakkablik taqqoslangan |

Synthetic e’lonlar haqiqiy haydovchilar guruhlariga yuborilmaydi; publisher adapteri natijani sanaydi. Real outbound alohida D sinovlari bilan tekshiriladi. Rate-limited Telegram navbati synthetic backendning 200 msg/s sinov natijasi bilan aralashtirilmaydi.

## 4. Phase 1 chiqish mezonlari

Majburiy:

- Real test akkaunti va mavjud guruhlarda kirish/chiqish yo‘li tekshirilgan, ishlatilgan son/versiya/resurs yozilgan.
- Monitoring oldi/OFF davrining import qilinmasligi va faol davr recovery nazorati ishlaydi.
- Qabul qilish/checkpoint/replay uchun zero silent loss va ichki duplicate yaratmaslik tekshirilgan.
- R35 retention arxitekturasining amalda bajarilishi tekshirilgan yoki aniq bloklovchi muammo ko‘rsatilgan.
- E02/E03 foydalanuvchi mezonlari o‘tkazilgan, E04 natijasi o‘lchangan.
- Kafka/RabbitMQ va TDLight bo‘yicha dalilli qaror tayyorlangan; mos kelmagan nomzod «tasdiqlangan» deb belgilanmagan.
- Offline edit/delete va noaniq send chegaralari hisobotda ochiq ko‘rsatilgan.

Ma’lumot sifatida: mavjud real guruhlar soni, ko‘proq guruhga prognoz, RAM/vCPU taxmini, 24/72 soat kuzatuv davomiyligi, real outbound imkoniyati. Haqiqiy 100 guruh sinovi shart emas; qilinmagan bo‘lsa `NOT_TESTED`.

PoC hisobotida har test uchun `PASS / FAIL / LIMITED / NOT_RUN`, dalil fayli, konfiguratsiya va izoh bo‘ladi. Umumiy «hammasi ishlaydi» xulosasi yetarli emas. Mandatory `FAIL` yashirilmaydi; keyingi fazaning shu natijaga bog‘liq qismi tuzatilmaguncha davom ettirilmaydi.

## 5. Keyingi ishlab chiqish bosqichlari

| Bosqich | Natija | Qabul qilish dalili |
|---|---|---|
| Phase 1 — PoC | TDLight, recovery/retention, broker va throughput bo‘yicha hisobot | A–E natijalari, tanlovlar va cheklovlar |
| Phase 2 — Poydevor | Modul chegaralari, migratsiya, owner/RBAC, konfiguratsiya, OpenAPI | Owner himoyasi va API huquq sinovlari |
| Phase 3 — Qabul | Manba/akkaunt/faol davrlar, durable ingest, purge, recovery | C sinovlari haqiqiy arxitekturada |
| Phase 4 — Filtr va hududlar | Qoidalar/lug‘at/niyat, ikki tomonlama route konteksti, dataset mezonlari | Belgilangan korpus, precision/recall hisobot va G05 |
| Phase 5 — So‘rov va dedup | Request parts, 30 daqiqa, manba bog‘lanishlari | Chegara, turli muallif va turli safar sinovlari |
| Phase 6 — Tarqatish | Routing/zaxira, edit/cancel, outbox, rate/permission, UNKNOWN | D va funksional sinovlar |
| Phase 7 — Boshqaruv | Admin Bot + Mini App, review approve/reject, jamoa, statistika/ogohlantirish | Rol bo‘yicha UI + backend sinovlari |
| Phase 8 — Ishonchlilik | To‘liq pipeline yuklama, crash/restart, backup/restore | E mezonlari to‘liq tizimda; resurs/retention dalili |
| Phase 9 — Ishga tushirish | Tasdiqlangan hosting, HTTPS/secrets/monitoring, operator yo‘riqnomasi | G06/G07/G08, real kichik pilot va restore tekshiruvi |

Phase 1 uchun yoziladigan tajriba kodi tayyor mahsulot sifatida ko‘rsatilmaydi. Production imkoniyatlari fazalar bo‘yicha qo‘shiladi; boshlang‘ich kichik pilot miqyosi hujjatda ko‘rsatiladi.

## 6. Funksional qabul qilish jadvali

| ID | Holat | Kutiladigan natija |
|---|---|---|
| F01 | Toshkent–Samarqand va teskari nom bilan qo‘shish | Ikkinchisi dublikat; mavjud guruh ko‘rsatiladi |
| F02 | Ikki qarama-qarshi safar | Bitta ikki tomonlama guruh; ikkita safar yo‘nalishi saqlanadi |
| F03 | Manzilsiz aniq mijoz, ma’lum manba route | Shu route guruhi; tomoni uydirilmaydi |
| F04 | Matndagi route manba route’dan farq qiladi | Matn ustun |
| F05 | Tuman va viloyat route | Parent region mos; asl tuman saqlanadi |
| F06 | Bir matnda ikki safar | Alohida qismlar to‘g‘ri son va manzilga |
| F07 | Mos guruh yo‘q | Faqat zaxira; umumiy barcha-so‘rovlar guruhi yo‘q |
| F08 | Keyin ilk bor route guruhi qo‘shish | Faqat yangi so‘rovlar; eski fallback e’lonlari ko‘chirilmaydi |
| F09 | Mavjud guruhni almashtirish | Yangi/PENDING yangi guruhga; SENT qayta chiqmaydi |
| F10 | Bir mijozning 29:59 da takrori | Bitta request, barcha source refs saqlanadi |
| F11 | 30:00 da yangi xabar yoki boshqa safar | Alohida request; oldingi takror oynani uzaytirmaydi |
| F12 | Turli odamlarning bir xil matni | Alohida requestlar |
| F13 | Noma’lum forwarded muallif | Faqat matn bilan noto‘g‘ri merge yo‘q |
| F14 | Eski event restartdan keyin qaytadi | 30 daqiqa o‘tsa ham yangi e’lon emas |
| F15 | UNCERTAIN uzoq kutadi | Qarorgacha matn qoladi, kutish vaqti ko‘rinadi |
| F16 | Admin/Super Admin approve | Odatiy dedup/routing bilan yetkazish |
| F17 | Admin/Super Admin reject | Matn tozalangan; source Telegram xabari qolgan |
| F18 | Moderator belgi/approve urinish | Belgi saqlanadi; yuborish yoki reject vakolati berilmaydi |
| F19 | Ikki admin parallel tasdiqlaydi | Bitta yakuniy qaror va bitta e’lon rejasi |
| F20 | Super Admin boshqa Super Adminni boshqaradi | Rad etiladi; owner boshqara oladi |
| F21 | Admin destination permission’siz | Rad etiladi; owner/Super Admin grantidan keyin ruxsat |
| F22 | Texnik ogohlantirish | Owner/faol Super Adminlarga shaxsiy; oddiy rollarga emas |
| F23 | OFF monitoring va oldingi outbound | Yangi ingest yo‘q, avvalgi queue davom etadi |
| F24 | Bekor qiluvchi edit, qisman yetkazilgan | SENT qoladi, yuborilmaganlari CANCELLED |
| F25 | Alohida yangi «mashina topdim» | Yangi e’lon yo‘q; begona eski request bekor qilinmaydi |
| F26 | Oddiy mazmunli edit | Asl e’lon qoladi, 60s update faqat dastlabki guruhlarda |
| F27 | Rad etilgan matn keyin edit bilan mijoz bo‘ldi | Yangi revisionning o‘zi bilan tahlil; o‘chirilgan tarix so‘ralmaydi |
| F28 | Caption/media | E’lon/review matni sifatida qabul qilinmaydi |
| F29 | Uzun original | Qismlardan aynan original tiklanadi, uzilishda qism holatlari aniq |
| F30 | Mijoz so‘rovi eski yoki vaqt yozilmagan | Yoshiga qarab avtomatik expiry/archive yo‘q |

Bu jadval implementation’ni takrorlaydigan testlar emas, foydalanuvchi ko‘radigan xulq va muhim failure holatlarining qabul mezonidir. Testlar faqat kod yozishga ruxsatdan keyin yaratiladi va bajariladi.

## 7. Keyingi agent/dasturchi uchun ish tartibi

1. README → TZ → qarorlar reyestri → ushbu rejani o‘qish.
2. Faqat `yolchi-bot` loyihasida ishlash. Mavjud `taxi-assistant` yoki LIMS loyihasini ushbu loyiha bilan aralashtirmaslik.
3. Kodga ruxsat bo‘lmaguncha konfiguratsiya/dastur skeletonini ham yaratmaslik.
4. Ruxsatdan keyin Phase 1 dan boshlash; eski umumiy guruh, 500 msg/s, review-only va ikki alohida yo‘nalish qoidalarini qaytarmaslik.
5. Kutubxona/broker tanlovi, keyingi o‘lchov va o‘zgarish dalilini qarorlar reyestriga qo‘shish.
6. Har fazada shu fazaga mos sinovlarni bajarish; bajarilmaganini yashirmaslik.
7. Maxfiy ma’lumot va real mijoz matnini Git yoki hisobotga tasodifan chiqarmaslik.
8. Tugallangan faza, tekshirilgan natija va qolgan shartlarni aniq aytish. Hujjatni ishchi mahsulot deb ko‘rsatmaslik.

## 2026-11-07: ish tartibi bo‘yicha yangi ko‘rsatma

Foydalanuvchi butun bot va Mini App’ni avval kodlashni, keyin sinashni buyurdi. Shu sababli Phase 2–8 kodini yozish PoC benchmark tugashini kutmaydi. Bu G01–G08 qabul mezonlarini PASS deb belgilamaydi. Yangi kodning funksional/yuklama/retention/real Telegram tekshiruvlari alohida keyingi bosqich. Davom etayotgan 30 daqiqalik benchmark to‘xtatilgan, uning qisman kuzatuvlari qabul sinovi natijasi emas.

## 2026-11-08: amaldagi ish tartibi

Egasi to‘liq kod va barcha lokal testlarni bajarishni tasdiqlagan; Telegramdan foydalanmaslikni buyurgan. Oldingi “testlar keyin” qaydi tarixiy. Phase 2–8 kodi yozilgan va lokal tekshiruvlar `LOCAL_TEST_REPORT.md`ga kiritiladi. Real Telegram yoki production mezonlari lokal natija bilan yopilmaydi.
