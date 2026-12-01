# Yolchi Bot: yozilgan ilova va operator yo‘riqnomasi

2026-11-08: butun bot + Mini App kodi yozilgan va egasi lokal testlarga ruxsat bergan. Tekshirilgan lokal natijalar `LOCAL_TEST_REPORT.md`da. Real Telegram va production tekshiruvi bajarilmagan.

## Kod tarkibi

- `uz.yolchi.bot`: Telegram autentifikatsiyasi, DB-backed qisqa sessiyalar, owner/team RBAC, hudud va yo‘nalishlar, monitoring davrlari, qoidaviy filtr, review, dedup, tahrirlar, durable inbox/outbox, publisher, alert va audit API’lari.
- `src/tdlight/.../bot`: TDLight live adapter, a’zolik tekshirish, matn/forward/reply, tahrir va delete hodisalari, cheklangan technical recovery.
- `frontend`: Telegram ichidagi React/TypeScript Mini App. Alohida parol, test login yoki frontendga token berish yo‘q.
- `uz.yolchi.poc`: oldingi PoC mustaqil saqlangan. Uning testlari butun ilovaning test natijasi emas.

## Lokal sozlash

1. `.env.bot`ni `.env.bot`ga ko‘chiring. Owner ID, DB paroli va BotFather tokenini faqat lokal faylga yozing; fayl huquqi `600` bo‘lsin.
2. Dastlab `YOLCHI_TELEGRAM_ENABLED=false` va `YOLCHI_BOT_ENABLED=false`. Account, test guruhlar va ruxsatlar tayyor bo‘lmaguncha uni yoqmang.
3. `bash scripts/bot.sh build` — frontend va backendni yig‘adi, avtomatik testlarni o‘tkazmaydi.
4. `bash scripts/bot.sh start` — loyiha uchun alohida PostgreSQL, Redis va app. Lokal manzil `http://localhost:8088`; Telegram Mini App HTTPS talab qiladi.
5. Domenni serverga yo‘naltirib `YOLCHI_DOMAIN`, `YOLCHI_MINI_APP_URL`ni to‘ldiring. `bash scripts/bot.sh https` Caddy orqali HTTPS’ni yoqadi. Deployment hali bajarilmagan.
6. Owner botga `/start` yuboradi. Tugma Mini App’ni ochadi. Owner ID frontenddan o‘zgartirilmaydi.
7. Userbot akkaunti tayyor bo‘lgach `TELEGRAM_API_ID` va `TELEGRAM_API_HASH`ni lokal sozlang. `bash scripts/bot.sh login` terminal orqali autentifikatsiya qiladi. Kod/2FA’ni faqat shu terminalga kiriting. Yakunda terminal jarayonini to‘xtatib, `YOLCHI_TELEGRAM_ENABLED=true` bilan odatiy app’ni ishga tushiring. Bir sessiyani ikkita app bilan ochmang.
8. Real pilotga o‘tilganda, chiqish va Admin Bot uchun `YOLCHI_BOT_ENABLED=true`ni ham yoqing. Zaxira guruhini belgilang; kerakli ikki tomonlama yo‘nalishlarni ulab chiqing. Publisher botga natija guruhlarida yozish huquqi bering. Userbot’ni manba guruhlarga qo‘shing, keyin Mini App orqali ulang va monitoringni yoqing.

Mini App’da manba guruhini Userbot ro‘yxatidan nomi bilan tanlang. Natija yoki zaxira guruhi ro‘yxatda bo‘lmasa, botni guruhga qo‘shib, Telegram’dagi guruh tanlovidan foydalaning. Jamoaga odam qo‘shishda bot chatida odamni tanlang, Mini App’dagi ro‘yxatni yangilang va rolni saqlang.

ARM64 native classifier odatiy. Intel/AMD uchun `TDLIGHT_NATIVE=linux_amd64_gnu_ssl3` bilan qayta build qiling. Native moslik tanlangan serverda alohida tekshiriladi.

## Broker va navbat

`YOLCHI_BROKER=database` boshlang‘ich rejim: PostgreSQL durable inbox/outbox orqali ish davom etadi. Kafka/RabbitMQ tanlovi benchmark tugamagani uchun qat’iy belgilanmagan.

- `YOLCHI_BROKER=kafka`: `YOLCHI_KAFKA_SERVERS`, `YOLCHI_KAFKA_TOPIC` (default `yolchi-ingress`). Operator topic/ACL/replicationni yaratadi. `acks=all`, idempotent producer, manual consumer commit.
- `YOLCHI_BROKER=rabbit`: `YOLCHI_RABBIT_URI` maxfiy lokal sozlama; durable quorum `yolchi-ingress`, publisher confirms va manual ack.

Brokerga faqat UUID reference chiqadi. DB admission qatori avval commit qilinadi. DB drainer broker uzilishida ham terminal ishlovni tugata oladi; broker broker-ackning o‘zi terminal ishlov deb ko‘rsatilmaydi. Mustaqil manbalar `YOLCHI_INGRESS_WORKERS=4` worker bilan parallel ishlanadi, bitta chat ichida tartib saqlanadi. 1..12 oralig‘i DB pool va o‘lchovga qarab sozlanadi. Bir nechta worker uchun DB row/advisory locklar bor. Haqiqiy capacity va HA alohida sinovdan o‘tadi.

Redis faqat kirish urinishlarini umumiy chegaralash uchun; xabar matni yoki shaxsiy sessiya payload’i keshga yozilmaydi. Redis vaqtincha yo‘q bo‘lsa lokal chegara saqlanadi. Sessiya va replay nazorati PostgreSQL’da.

## Noaniq yuborish va huquqlar

Timeout, process uzilishi, noto‘g‘ri yoki noaniq Bot API javobi `UNKNOWN`. Bunday xabar avtomatik qayta yuborilmaydi. Super Admin Telegram’dagi xabarni ko‘rgach yuborilgan deb tasdiqlaydi yoki yuborilmaganiga ishonch hosil qilgach qayta urinishni tanlaydi. Qo‘lda tasdiqlangan xabarga keyingi yangilanish alohida yuboriladi. Har qaror auditda yoziladi.

`429 retry_after` saqlanadi; scope noma’lum bo‘lgani uchun dastlab konservativ bot-wide pause qo‘llanadi. `403` uchun `BLOCKED_PERMISSION` va huquq tiklangach davom ettirish bor. `400` va boshqa aniq 4xx rad javoblari `FAILED` bo‘ladi; permission tekshiruvi ularni avtomatik qayta yubormaydi. Operator sababni tuzatib, aniq yuborilmaganini tasdiqlagach qayta urinadi. Shu guruhdagi noaniq xabar tartibni saqlash uchun keyingi yuborishlarga ham to‘siq bo‘lishi mumkin; boshqa guruhlar mustaqil.

## Ma’lumot saqlash

Aniq non-request matni admission’dan oldin chiqarib tashlanadi. Qolgan payloadlar AES-GCM bilan alohida kalitlarda shifrlanadi. DB, WAL va brokerda ochiq matn bo‘lmaydi. Har tahrir, inbox va yetkazish payload’i alohida kalitdan foydalanadi. Review rad etilsa shu rad etilgan matn va uning review tahrirlari kalitlari o‘chiriladi; ilgari qabul qilingan mijoz tarixi saqlanadi.

`payload-keys` volume **snapshot yoki umumiy backupga kiritilmaydi**. `scripts/backup.sh` faqat GPG bilan shifrlangan DB dump chiqaradi. `scripts/restore.sh` faqat yangi `yolchi_restore_*` bazaga tiklaydi; ilovani avtomatik unga o‘tkazmaydi. DB backupning o‘zi kalitlarsiz matnlarni ochmaydi. Jonli kalit volume yo‘qolishi mijoz/UNCERTAIN payloadlarini qayta ochib bo‘lmasligiga olib keladi; to‘liq disaster recovery va retentionga mos kalit replikatsiyasi G04/G07 bosqichida tanlanadi.

Key deletion yoki OS faylini o‘chirish SSD, snapshot, TDLib memory/cache va barcha backup nusxalarida fizik yo‘qolishni o‘z-o‘zidan isbotlamaydi. Lokal key deletion va oldingi backupdan rad etilgan matnni qayta ochib bo‘lmasligi sinovda tekshirilgan; barcha tashqi saqlash qatlamlari bo‘yicha to‘liq 5 daqiqalik kafolat berilmaydi. TDLib message/file/chat DB o‘chirilgan; session storage shifrlangan diskda saqlanishi kerak.

## Kuzatuv

`bash scripts/bot.sh monitor`: Prometheus `localhost:9091`, Grafana `localhost:3008`; faqat lokal portlar. Monitoringni birinchi marta yoqishdan oldin loyiha ildizida faqat egasi o‘qiydigan `.env.grafana` faylini yarating (ruxsat `0600`). Undagi `GF_SECURITY_ADMIN_PASSWORD` qiymatiga parol menejerida yaratilgan kamida 16 belgili tasodifiy parolni yozing. Bu fayl faqat Grafana xizmatiga beriladi. Eski o‘rnatishlarda `GRAFANA_ADMIN_PASSWORD` ham qo‘llanadi. Mavjud Grafana bazasida parolni almashtirganda admin hisobini ham yangilang. Faqat faylni almashtirish yetarli bo‘lmaydi. Actuator 9090 porti faqat Docker tarmog‘ida; Caddy undan tashqi foydalanishga yo‘l qo‘ymaydi.

Dashboard, navbat, review, UNKNOWN, DB pool, JVM/CPU, HTTP latency metrikalari. Ogohlantirishlar owner/faol Super Adminlarga; botga `/start` qilmagan shaxsga yetmasa Mini App’da undelivered holati ko‘rinadi.

## Chegaralar — sinovda yopiladi

- Real Telegram akkaunti/guruhlar hali ulanmagan. End-to-end, Telegram limit, recovery va login tekshirilmagan.
- History API faqat texnik recovery ichida, faol davrning pastki chegarasigacha ishlatiladi. Qo‘lda OFF davri import qilinmaydi. Telegram barcha oraliq edit/delete tarixini berishi kafolatlanmaydi.
- Recovery har safar cheklangan sahifalar va retained xabarlar tekshiruviga ega; katta uzilishdagi completeness va FLOOD_WAIT xulqi sinovda o‘lchanadi, kafolat deb ko‘rsatilmaydi.
- Boshlang‘ich hudud lug‘ati viloyatlar va ayrim shaharlardan iborat; qolgan tuman/aliaslarni UI orqali qo‘shish mumkin. Filtr real o‘zbek/rus korpusi bo‘yicha o‘lchanmagan. O‘xshashlikda konservativ fingerprint qo‘llanadi: noaniq takrorlar alohida qoladi.
- 100 mantiqiy guruhdagi sintetik test, kechikish, resurs, rollar, retention va restore natijalari `LOCAL_TEST_REPORT.md`da. Bu 100 real Telegram guruh tekshirildi degani emas.
- AI keyingi ish; hozir UNCERTAIN faqat admin tekshiruvi. Olindi tugmasi, to‘lov, multi-tenant va umumiy broadcast guruh yo‘q.

## API kontrakti

Barcha `/api` amallar `Authorization: Bearer <memory-only session>` talab qiladi, `/api/auth` bundan mustasno. GET ro‘yxatlar `offset`, 100 ta sahifa va `hasMore` bilan qaytadi. UUID/string/Telegram ID qiymatlar foydalanuvchi belgilagan turlar bo‘yicha tekshiriladi. API xatolari `error` matni bilan; token va message body loglanmaydi.

- `POST /auth`: Telegram `initData`; `GET /me`; `POST /logout`.
- `GET /dashboard`, `/sources`, `/routes`, `/regions`, `/requests`, `/reviews`, `/deliveries`, `/queues`, `/team`, `/settings`, `/rules`, `/accounts`, `/alerts`, `/audit`.
- `POST /sources`, `/sources/{id}/monitoring`; `GET /sources/{id}/periods`.
- `POST /routes`, `PUT /routes/{id}/destination`, `POST /regions`.
- `GET /requests/{id}`; `POST /reviews/{id}/label`, `/reviews/{id}/decision`; `GET /reviews/{id}/labels`.
- `POST /team`; `PUT /settings/{key}`.
- `POST /deliveries/{id}/resolve` (version bilan, faqat Super Admin/owner).
- `POST /rules`, `/rules/{id}/validate`, `/rules/{id}/activate`.
- `GET /userbot/status`, `POST /userbot/reconnect`.

Telegram autentifikatsiyasi: https://core.telegram.org/bots/webapps#validating-data-received-via-the-mini-app
Bot API: https://core.telegram.org/bots/api
TDLight: https://github.com/tdlight-team/tdlight-java

## Yig‘ish holati

Frontend TypeScript/Vite build muvaffaqiyatli. Vite 7.3.7 ga yangilangan, npm o‘rnatish hisobotida ma’lum zaifliklar soni 0. Java 21 + TDLight bilan backend package ham tayyorlanadi; funksional, integratsion, brauzer va yuklama tekshiruvlari alohida hisobotda qayd qilinadi. Build muvaffaqiyati botning barcha xulqi sinovdan o‘tganini anglatmaydi.

Admin review formasida noaniq safarlarni qo‘lda ajratish va hudud/son/vaqtni belgilash mumkin. Qo‘lda berilgan tahlil revision bilan saqlanadi. Qoidalarning validatsiya endpointi ham ishlovdagi classifier yo‘lini qo‘llaydi; bu endpoint sintetik misollar bilan backend va UI’da sinovdan o‘tgan; vakillik qiladigan real dataset bilan baholanmagan.

## Lokal testlarni qaytarish

`bash scripts/local-tests.sh unit|ui|load|all`. `all` kamida 34 daqiqa yuklama testlari va boshqa tekshiruvlarni bajaradi. Faqat `yolchi_*_test` sintetik bazalari tozalanadi; production `yolchi` bazasiga tegmaydi. `ui-tests` barcha tashqi brauzer so‘rovlarini bloklaydi va Telegram WebApp obyektini lokal fixture bilan almashtiradi.

`RecoveryHarness`, `LocalHarness` va `ApplicationLoad` faqat test classpath’da; production JAR ichida yo‘q. `scripts/packaged-smoke.py` faqat localhost va aniq sintetik token uchun yozilgan; real credential bilan ishlatilmang. Sinov fixture va `.env.bot`ni production konfiguratsiyasiga ko‘chirmang.

API so‘rov kontrakti: [OpenAPI](openapi.json). `python3 scripts/generate-api-doc.py` bilan qayta yaratiladi.

Jarayon uzilishi testi: `bash scripts/local-crash-test.sh`. Har run yangi sintetik baza yaratadi; 77/78 chiqish kodlari ataylab JVM uzilishidir, oxirgi verify esa 0 bilan tugashi kerak.

Production broker adapterlarini alohida tekshirish: `bash scripts/local-broker-tests.sh`. `local-tests.sh all` crash va broker sinovlarini ham bajaradi. Brokerlar bitta lokal node; HA natijasi deb talqin qilinmaydi.

## 2026-11-09: guruh tanlash va dublikat

Manba, yo‘nalish va zaxira sozlamalarida Userbot ko‘radigan guruhlarni nomidan tanlash mumkin. Ro‘yxat chat metama’lumotlaridan olinadi, xabar tarixi skanerlanmaydi. Guruh ro‘yxatda ko‘rinishi Userbot shu guruhga a’zo ekaniga bog‘liq; natija guruhi uchun nashr qiluvchi botning yozish huquqi alohida tekshiriladi. Ro‘yxatda ko‘rinmaydigan guruhni ID orqali kiritish saqlangan.

Bir xil muallif, aniq bir xil yo‘nalish, yo‘lovchi soni va safar vaqti bilan 30 daqiqa ichidagi xabarlarda tinish belgilari, `moshina`/`mashina` va `taxi`/`taksi` farqlari birlashtiriladi. Boshqa noaniq matnlar va bir nechta mos nomzod alohida qoladi. Bu umumiy semantik yoki barcha imlo xatolarini taniydigan AI emas.


### Admin qarorlaridan o‘rganish

Tekshiruvdagi yakuniy tugmalar: **Mijoz**, **Haydovchi**, **Reklama**, **Boshqa**. Faqat Admin/Super Admin/Egasi bergan, joriy revision uchun muvaffaqiyatli saqlangan qaror o‘rgatadi; moderatorning taxminiy belgisi o‘rgatmaydi. API `POST /api/reviews/{id}/decision` tanlangan `category` (`CUSTOMER_REQUEST`, `DRIVER_OFFER`, `ADVERTISEMENT`, `OTHER`) va unga mos `approve` qiymatini oladi. Eski `approve:false` so‘rov ishlaydi, lekin turi noma’lum bo‘lgani uchun namuna yaratmaydi.

`review_examples` bazada saqlanadi va qayta ishga tushganda ham qoladi. Telefon/@username, ma’lum hududlar va sonlar bir qolipga keltiriladi; rad etilgan asl matn o‘rniga butun xabarning xeshli so‘z/yonma-yon so‘z belgilari saqlanadi. Kamida 4 mazmunli bo‘lak talab qilinadi; juda qisqa yoki 4000 belgidan uzun matn umumiy qoida bo‘lmaydi. To‘liq qolip mosligi yoki kamida 8 bo‘lakli xabarda 92% belgi o‘xshashligi kerak. So‘roq va asosiy niyat/inkor belgilari fuzzy moslikda bir xil bo‘lishi shart. Fuzzy qidiruv eng yangi 10 000 namunada cheklangan; to‘liq qolip mosligi barcha saqlangan namunalardan indeks bilan tekshiriladi.

O‘rganilgan mijoz niyati safar/hudud tahlilini qayta ishlatadi: oldingi xabarning yo‘nalishi, yo‘lovchi soni yoki qabul qiluvchi guruhi nusxalanmaydi. Admin namunalari o‘zaro yoki qat’iy filtr xulosasi bilan zid bo‘lsa, xabar qayta tekshiruvga tushadi. Qaror saqlanishi va namuna yozilishi bitta tranzaksiyada; rollback yoki eskirgan revision o‘rgatmaydi. Mavjud umumiy «mijoz emas» tarixidan haydovchi/reklama turi taxmin qilib olinmaydi. Sinovlar sintetik lokal bazada, haqiqiy Telegram jo‘natishlarisiz ishlatiladi.


### Lokal Mini App’ni botdan tiklash

Egasi botga `/start` yuborganda «Boshqaruvni ochish» ostida **♻️ Mini App’ni tiklash** tugmasini oladi. `/recover` ham shu vazifani bajaradi. Tugma faqat egasining shaxsiy chatida ishlaydi; oddiy Admin va Super Adminlarga berilmaydi. Takroriy bosishlar bitta `mini_app_recovery_jobs` so‘roviga birlashadi; so‘rov yaratilgandan keyingi bir daqiqalik cheklov qayta-qayta restart bo‘lishini oldini oladi. So‘rov, holat, urinishlar, oxirgi xato va natija URL’i bazada saqlanadi.

`uz.yolchi.pilot-https` LaunchAgent botdan va Docker’dan tashqarida har 10 soniyada tekshiradi. Internet yo‘qligida so‘rov kutadi va tunnel bekorga almashtirilmaydi. Docker javob bermasa Docker Desktop’ni ochadi; lokal app javob bermasa PostgreSQL/app’ni ko‘tarib app’ni qayta ishga tushiradi. Restart urinishlari ikki daqiqadan tez takrorlanmaydi. Internet qaytgach HTTPS/tunnel/DNS tekshiriladi; kerak bo‘lsa manzil yangilanib bot qayta ko‘tariladi. Egasi va faol jamoa a’zolarining eski menyu tugmalari yangilanadi. Tugma so‘rovining natijasi o‘sha bot xabarini tahrirlab **Tiklandi — ochish** tugmasi bilan ko‘rsatiladi; dublikat status xabarlari yuborilmaydi.

Avtomatik tekshiruvlarda Telegram boshqaruv manzillari kamida har 5 daqiqada qayta moslanadi. Saqlangan sog‘lom holat bo‘lsa tunnelni qayta yoqmaydi. Sozlama va barcha tugmalar tekshirilib bo‘lmaguncha tiklash muvaffaqiyatli deb yozilmaydi. Mac o‘chgan yoki foydalanuvchi tizimga kirmagan paytda LaunchAgent ishlamaydi. Sinovlar uchun `python3 -m unittest discover -s scripts -p 'test_pilot_https.py'` va `bash scripts/local-tests.sh unit` ishlatiladi; internet uzilishi testlarda taqlid qilinadi.


### Mijoz bilan bog‘lanish havolasi

Mijozning username’i bo‘lsa `@username` va `https://t.me/username` havolasi beriladi. Username yo‘q, lekin yuboruvchining Telegram foydalanuvchi identifikatori ma’lum bo‘lsa, xabarda raqam o‘rniga **Mijoz profilini ochish** bosiladigan matni yuboriladi. Havola Telegram `text_link` entity orqali beriladi; asl mijoz xabari HTML/Markdown sifatida talqin qilinmaydi va o‘zgartirilmaydi. Kontakt va manba havolalari navbatga qo‘yilish paytida saqlanadi; uzun xabarning faqat birinchi qismida kontakt entity bo‘ladi. Eski navbatdagi `tg://user?id=...` kontakt satri ham jo‘natish vaqtida tushunarli yorliqqa almashtiriladi.

Telegram profil havolasini aniq HTTP 400 bilan rad etsa, jo‘natilmagani ma’lum bo‘lgani uchun shu yetkazish bir marta asl manba xabariga havola bilan qayta uriniladi. Natijasi noma’lum yuborishlar qayta jo‘natilmaydi. Yuboruvchi profili ham, manba havolasi ham mavjud bo‘lmasa, profil taxmin qilib yaratilmaydi. Telegram profilga kirish imkoniyati foydalanuvchining maxfiylik sozlamalariga ham bog‘liq: https://core.telegram.org/bots/api#formatting-options.

Telegram ba’zan HTTP 200 qaytarsa ham foydalanuvchi mention’ini javobdagi `entities`dan olib tashlaydi. Publisher buni ham tekshiradi: yangi xabar yuborish o‘rniga o‘sha yuborilgan xabarning kontakt satrini manba havolasiga tahrirlaydi. Birinchi qismda **Mijoz yozgan xabarni ochish** manba tugmasi ham doim beriladi; tahrir ulanish sabab tugamasa ham shu tugma qoladi. To‘g‘ri saqlangan `text_mention`/`text_link` esa almashtirilmaydi.


### Xabarning umumiy belgilarini baholash (V13)

Qisqa mijoz so‘rovi faqat bitta aniq safar shakli bo‘lganda taniladi: ma’lum manzil va «odam/kishi/pochta bor», yoki odam soni va safar vaqti. Vaqt yozilishi «odam bor» uchun majburiy emas. So‘roq, inkor, ikki xil odam soni, noaniq hudud nomi va zid taklif tekshiruvda qoladi. Toshken/Toshkend, Samarqan/Samrqand, moshin, surochni kabi cheklangan yozilish variantlari tahlil uchun tenglashtiriladi, asl matn o‘zgarmaydi. Manzil qo‘shimchasi alohida yozilishi ham taniladi. Noma’lum mahalla so‘zi hudud lug‘atiga o‘zboshimchalik bilan qo‘shilmaydi; qolgan ma’lum manzil va saqlangan manba yo‘nalishi konteksti ishlatiladi, bir nechta safar esa aniqlashtirishga yuboriladi.

Haydovchi uchun mustaqil belgilar yig‘iladi: mashina taklifi (+3), model bilan sig‘im (+2), bagaj (+3), xizmat tavsifi (+3), joy/odam olish (+5), manzil bilan yo‘lga chiqish (+2), ko‘p manzil (+1), boshqa dalil bo‘lsa telefon (+1). Yetarli boshqa dalillar bo‘lgandagina batafsil e’lon yana +1 beradi. Kamida 7 ball bo‘lsa haydovchi deb olinadi; avvalgi aniq taklif qoidalari ham saqlanadi. Emoji o‘zi ball bermaydi. So‘roq, inkor va birovning gapini keltirish qo‘shimcha haydovchi dalili sifatida olinmaydi. Mustaqil aniq mijoz talabi bilan haydovchi taklifi birga bo‘lsa UNCERTAIN bo‘ladi.

Reklamada mahsulot/xizmat savdosi, kanal/botga chaqirish, ish/daromad targ‘iboti va guruhning avtomatik odam qo‘shish talabi kombinatsiyalari tekshiriladi. Uzunlikning o‘zi reklama yoki haydovchi degani emas. Tayyor kuzatuv rejimi emas, qoidalar va dalillar asosidagi konservativ tahlildir.

Admin namunalari o‘zaro zid bo‘lmasa, ikki nomijoz tur o‘rtasidagi (masalan haydovchi/reklama) oddiy qoida farqi qayta tekshiruv yaratmaydi: admin namunasi ustun. Mijoz–nomijoz ziddiyati tekshiruvga qoladi. Eng kamida 20 mazmunli bo‘lakli nomijoz e’lonlarida bir xil niyat/inkor tayanchlari, kamida 84% umumiy belgi mosligi va 91% qamrov bilan kichik izoh/adjektiv farqlariga ruxsat beriladi. Qolgan fuzzy mosliklar uchun oldingi 92% mezon saqlanadi; bu mezon ehtimollik foizi emas.

Har yangi xabar uchun `messages.classification_reason` va qabul bosqichi uchun `inbox.classification_reason` saqlanadi; avtomatik rad etilgan asl matn saqlanmaydi. Admin qarori oldingi avtomatik sababni «Admin qarori» bilan almashtiradi. Tekshiruv kartasi joriy sababni ko‘rsatadi. Qoidalarning aniq sabablari xabar matni yoki telefonni o‘z ichiga olmaydi.

`src/test/resources/intent-regression.json` — aloqa raqamlari sintetik bo‘lgan haydovchi/reklama/mijoz/noaniq aralash regressiya to‘plami. `reports/filter-intent-regression.json` har bir misol uchun kutilgan/haqiqiy toifa va sababni, shuningdek o‘tkazib yuborilgan mijozlar hamda noto‘g‘ri mijozga aylantirilgan misollar sonini beradi. Ushbu nazorat to‘plamidagi natija real oqimning umumiy aniqlik o‘lchovi emas. Tekshiruv ishlari uchun hozirgi navbat API orqali o‘qiladi; avtomatik yopish yoki qayta yuborish bajarilmaydi.


### Filtr sifati, hududlar va suhbat (V14)

Umumiy holatdagi **Filtr sifati** kartasi oxirgi 30 kunning admin baholarini ko‘rsatadi: mijoz/haydovchi/reklama qarorlari, noaniqdan tasdiqlanganlar va avtomatik mijoz deb olingan, keyin admin tuzatgan xatolar. `filter_feedback` bir xabar revision’i uchun bir marta dastlabki taxmin/sabab va yakuniy qarorni saqlaydi. Noaniqni mijoz deb tasdiqlash avtomatik xato deb sanalmaydi. Eski qarorlar dastlabki taxmini noma’lum deb ko‘chiriladi; to‘g‘ri taxmin yoki umumiy aniqlik foizi o‘ylab topilmaydi. O‘qilmagan yoki admin baholamagan avtomatik radlarning xatolarini bu statistika o‘lchamaydi. Mijoz so‘rovi → Batafsil → **Tasnifni tuzatish** orqali avtomatik noto‘g‘ri mijozni Admin/Super Admin/Egasi haydovchi/reklama/boshqa turga o‘zgartiradi. Kutilayotgan yuborishlar bekor bo‘ladi, oldin Telegramga yetkazilgan xabar o‘chirib tashlanmaydi. Rad etilgan asl matn kaliti o‘chiriladi, o‘rganish uchun kontaktlarsiz xesh belgilari qoladi. Takroriy/eskirgan qaror statistika yoki o‘rganishga ikkinchi marta yozilmaydi.

Boshlang‘ich lug‘atga Chilonzor, Qo‘yliq (Toshkent); Toyloq/Tayloq (Samarqand); Jartepa/Jartipa, Chumchuqli, Muminobod/Mumunobod va Terak (Urgut) qo‘shiladi. Jartepa endi Urgutning taxallusi emas, alohida ichki hudud; mavjud Urgut yo‘nalishlari ajdod bog‘lanishi orqali ishlashda davom etadi. Mavjud ID va yo‘nalishlar qayta yaratilmaydi. Ota viloyat/shahar manzilning neytral yorlig‘i bo‘lsa (`Toshkent Chilonzoridan`), ikki safar deb hisoblanmaydi. Ikki aniq mustaqil yo‘nalish (`Samarqandga va Urgutga`) yoki bir xil nomli ikki hudud tekshiruvda qoladi. Yangi mahalla yozilishlari Hududlar bo‘limida odatdagidek tahrirlanadi.

Hududlar uchun tekshirilgan rasmiy manbalar: [Chilonzor hokimligi](https://chilonzor.tashkent.uz/uz/about/contacts), [Qo‘yliq-1 dahasi](https://gov.uz/oz/mirobod/news/view/227052), [Toyloq](https://gov.uz/oz/tayloq/contacts), [Urgut mahallalari ro‘yxati](https://samarqand.saylov.uz/storage/Yangiliklar/13.pdf). Har qanday Qorasuv kabi bir nechta joyda bo‘lishi mumkin bo‘lgan nomlar avtomatik bitta viloyatga biriktirilmaydi.

`2 kishimiz`, `ha kerak`, `hozir` kabi qisqa javoblar uchun faqat bazadagi, o‘chirilmagan, tasdiqlangan bitta safarning `message_analysis` ma’lumoti ishlatiladi. Aniq Telegram reply o‘sha chatda 2 soatgacha; reply bo‘lmasa o‘sha akkaunt/chat/yuboruvchining oxirgi 15 daqiqadagi yagona faol so‘rovi kerak. Eski, boshqa chat, anonim muallif, noaniq ota-xabar yoki bir nechta safar bo‘lsa kontekst taxmin qilinmaydi. Boshqa odamning reply’i oldingi odam sonini meros olmaydi; uning faqat vaqt yozgan javobi yangi mijoz yaratmaydi. Niyatli taklif/reklama/telefon-only/inkor oddiy suhbat javobi sifatida qabul qilinmaydi.

Bir muallif davomiy javobida bitta request yangilanadi; o‘zgarmagan «ha kerak» dublikat e’lon yaratmaydi. Kutilayotgan e’londa yangi son/vaqt ishlatiladi, yuborilgan e’lon bo‘lsa o‘sha xabarga reply tarzida yangilanish yuboriladi. Generation qiymati saqlanadi; ketma-ket javoblarda faqat eng yangi ma’lumot rejalashtiriladi. UNKNOWN/SENDING natijasi o‘zgartirilmaydi, tekshiruv/jo‘natish tugashi kutiladi. `conversation_links` ota-xabarni saqlaydi; yangi asl matn tahrirlanmaydi va yuborishda oldingi xabari ham tushunarli ko‘rsatiladi.

## 2026-11-21: pilot bazasining alohida zaxirasi va tiklash sinovi

`scripts/backup.sh` odatda `yolchi_pilot` bazasini oladi; kerak bo‘lsa `YOLCHI_BACKUP_DB` bilan manba aniq belgilanadi. `YOLCHI_BACKUP_RECIPIENT` oldindan ishonchli GPG kalitiga ishora qiladi va GPG hostda o‘rnatilgan bo‘lishi kerak. Dump oqimda shifrlanadi, xato yuz bersa tugallanmagan fayl o‘chiriladi. Skript ishchi servisni qayta ishga tushirmaydi. `YOLCHI_BACKUP_DIR` bilan zaxiraning saqlanish joyi tanlanadi; serverdan alohida saqlash va ishlaydigan kalitlarni boshqarish hali sozlanmagan.

`scripts/restore.sh FAYL yolchi_restore_NOM` avval shifrlangan dumpni tekshiradi, keyin yangi, ajratilgan bazaga tiklaydi. Mavjud baza ustidan yozmaydi va ilovani tiklangan bazaga ulamaydi. Tiklash muvaffaqiyatsiz bo‘lsa, yangi ajratilgan baza tekshiruv uchun qoladi. 2026-11-21 kuni faqat sun’iy yozuvli alohida PostgreSQL bazasi va vaqtinchalik GPG kaliti bilan shifrlash/tiklash, manba bazasini tiklash nomi sifatida rad etish, mavjud tiklash bazasini ustidan yozishni rad etish sinovdan o‘tdi.

**Bu hali to‘liq avariya tiklash yechimi emas.** Zaxirada xabar kalitlari va Userbot sessiyasi yo‘q. Ishchi kalitlar yo‘qolsa faqat DB dumpdan xabar matnlarini ochib bo‘lmaydi; Userbot sessiyasi yo‘qolsa qayta kirish kerak bo‘ladi. Kalitlarni oddiy o‘zgarmas arxivga zaxiralash keyinchalik rad etilgan xabarlarning eski kalitlarini saqlab qoladi va o‘chirish kafolatini buzadi. Bekor qilingan kalitlarni zaxiradan ham boshqarib o‘chira oladigan alohida yechim va foydalanuvchi bilan kelishilgan saqlash siyosati, haqiqiy GPG kalitlari, xavfsiz alohida saqlash, avtomatik jadval hamda to‘liq tiklash sinovi hali talab qilinadi. Mac hostda GPG topilmadi; sinovdagi kalit va GPG faqat ajratilgan test konteynerida bo‘lgan.

## Gemini yordamchi tasnifi

`GEMINI_AI_ENABLED=true` va `GEMINI_API_KEY` konfiguratsiyasida filtr noaniq deb topgan yangi xabarlar uchun alohida DB vazifa yaratiladi. Model `GEMINI_MODEL` orqali tanlanadi (standart `gemini-3.1-flash-lite`), 24 soatdagi so‘rovlar `GEMINI_DAILY_LIMIT` bilan cheklanadi (standart 100). Alohida worker HTTP so‘rovini DB tranzaksiyasidan tashqarida bajaradi; xato, limit, timeout, rad javobi, noaniqlik yoki ishlovchining uzilishi xabarni admin tekshiruviga qoldiradi. Eski noaniq xabarlar avtomatik qayta ishlanmaydi. Xabar tahrirlangan yoki admin qaror bergan bo‘lsa, AI javobi qo‘llanmaydi; AI qarori admin o‘qitish namunasi sifatida yozilmaydi. Mijoz uchun yo‘nalish ajratilmasa, AI javobidan qat’i nazar admin tekshiradi.

Telefon raqami, username, havola, email va odatiy Telegram ID shakli yuborishdan oldin yashiriladi. Noodatiy yozilgan kontaktlar yoki odam ismlarini avtomatik yashirish kafolatlanmaydi; modelga xabar matnining qolgan qismi yuboriladi. Modelning o‘z ishonch belgisi statistik aniqlik kafolati emas. Gemini javobi va asl matn logga yozilmaydi. `GEMINI_AI_ENABLED=false` orqali yangi vazifalarni o‘chirib qo‘yish mumkin. API kaliti chatda ko‘rinib qolgan bo‘lsa, Google AI Studio’da bekor qilib, yangisini `.env.bot`ga yozish kerak.

Lokal testlar: sun’iy xabarlar bilan HTTP redaksiya va javob validatsiyasi, admin bilan parallel qaror, xatolik/noaniqlik fallback, avtomatik mijoz va haydovchi holatlari. To‘rtta sintetik misol bilan haqiqiy Gemini API tekshirildi; bu real xabarlardagi aniqlik foizini isbotlamaydi. O‘zgarishlar ishlayotgan appga qayta yig‘ilib qayta ishga tushirilmaguncha ta’sir qilmaydi.

### Gemini qayta urinishlari

Gemini `503`, `429` yoki tarmoq/timeout xatosi bersa, vazifa alohida DB navbatida jami uch martagacha urinadi: dastlabki urinishdan so‘ng taxminan 2, keyin 4 soniya kutadi (tasodifiy kichik qo‘shimcha va `Retry-After` chegarasi bilan). Kutayotgan vazifa boshqa tayyor AI vazifalarini to‘sib qo‘ymaydi. Admin oldin qaror qilsa yoki xabar tahrirlansa eski vazifa qayta yuborilmaydi; urinishlar tugasa admin tekshiruvi qoladi. Kunlik limit har bir HTTP urinishini hisobga oladi. Noaniq, noto‘g‘ri formatli yoki autentifikatsiya xatoli javob qayta yuborilmaydi va admin tekshiruviga qoladi. Provayder mavjudligi yoki model aniqligiga kafolat berilmaydi.

### Boshqa bot yuborgan buyurtmalar

Tarkibida buyurtma, yo‘nalish va yo‘lovchi soni ko‘rsatilgan tuzilmali xabar boshqa bot yuborgan haqiqiy mijoz buyurtmasi bo‘lishi mumkin. Gemini uchun bunday olinmagan buyurtma misoli qo‘shilgan. Mijozning asl shaxsi va buyurtma holati avtomatik tasdiqlanmagani uchun bunday xabar dastlab admin tekshiruviga tushadi; Gemini uni «boshqa» desa ham o‘chirilmaydi, «mijoz» desa ham boshqa bot mijoz sifatida avtomatik ko‘rsatilmaydi. Admin asl shaxs va buyurtma holatini tekshirib qaror qiladi. Bu himoya statusi noaniq yoki allaqachon olingan buyurtmani avtomatik tarqatishdan saqlaydi. Oddiy buyurtma qabul qilindi bildirishnomasi avvalgi OTHER tartibida qoladi.

### Gemini 429 tezlik nazorati

Gemini so‘rovlari orasida `GEMINI_MIN_INTERVAL_SECONDS` (standart 15 soniya) saqlanadi. So‘rov vaqtini cheklash va umumiy pauza PostgreSQL `settings` jadvalida, advisory lock bilan muvofiqlashtiriladi. `429` qaytganda barcha Gemini so‘rovlari vaqtincha to‘xtaydi; `Retry-After` headeri yoki Google `RetryInfo.retryDelay` qiymatidan kattasi hisobga olinadi va 60 soniyaga qisqartirilmaydi. Kutish ko‘rsatilmasa dastlab kamida 30 soniya, keyin 60 soniya qo‘llanadi. 503 va tarmoq xatolari uchun alohida avvalgi qayta urinish tartibi qoladi. Jami uchta urinish va 24 soatlik sarf chegarasi saqlanadi, natija chiqmasa admin ko‘radi. Yangi interval va retry testlari faqat sintetik bazada tekshirilgan; provayderning haqiqiy quota/limitini ko‘paytirmaydi va 429 butunlay yo‘qolishini kafolatlamaydi.
