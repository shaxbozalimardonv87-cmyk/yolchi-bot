# Xavfsizlik sozlamalari

Mini app barcha so‘rov tanalarini parserdan oldin 65536 bayt bilan chegaralaydi. Chegara Content-Length, chunked HTTP/1 va hajmi oldindan ma’lum bo‘lmagan oqimlar uchun bir xil. API yo‘llari oddiy ASCII yo‘llardir; foiz bilan kodlangan, matrix parametrli yoki dot-segmentli yo‘llar rad etiladi. Query parametrlarda odatiy URL kodlash ishlaydi.

## Proxy va kirish limiti

Kirish limiti har bir haqiqiy mijoz IP manziliga 15 urinish/daqiqa. Forwarded manzil faqat `YOLCHI_TRUSTED_PROXY_IPS`dagi aniq TCP peer IPdan kelganda olinadi. Standartda faqat `X-Yolchi-Client-IP` ishlatiladi; X-Forwarded-For zanjiri ishonchli manba hisoblanmaydi. Ishonchli proxydan IP kelmasa yoki sarlavha noaniq bo‘lsa, login rad etiladi.

`compose.yml`dagi Caddy alohida ingress tarmog‘ida 172.30.82.2 manziliga ega. Ilova faqat shu manzilni ishonchli deb oladi; Caddy mijoz yuborgan X-Yolchi-Client-IPni o‘z TCP mijoz manziliga almashtiradi. Standart HTTPS deployment shu tarzda ulangan. Serverda bu subnet band bo‘lsa, ingress subneti, Caddy manzili va appdagi ishonchli IPni birga o‘zgartiring. Ilovaning 8088 porti faqat localhostga ochiq qolishi kerak.

Lokal Cloudflare pilotida `scripts/pilot-https.py` tunnel konteynerining amaldagi IPsini avtomatik yozadi va CF-Connecting-IPni faqat shu peerdan qabul qilishni sozlaydi. Tunnel qayta yaratilganda eski IP almashtiriladi. `.env.bot`, `compose.pilot.yml`, kalitlar va sessiyalar Gitga kiritilmaydi.

## GitHub va bog‘liqliklar

Repository private qoladi. Dependabot ogohlantirishlari va xavfsizlik yangilashlari yoqilgan; `.github/dependabot.yml` haftalik tekshiradi. Yangilashlar avtomatik merge qilinmaydi: o‘zgarishlar lokal testlardan o‘tkaziladi. GitHub va Telegram egasi hisoblarida ikki bosqichli himoyani saqlang. Kalitlarni chat yoki issue ichiga joylamang.
