INSERT INTO regions(id,name,aliases) VALUES
(1,'Toshkent','toshkent,tashkent,ташкент,тошкент,tsh'),(2,'Samarqand','samarqand,samarkand,самарканд,самарқанд,sam'),
(3,'Buxoro','buxoro,bukhara,buhoro,бухара,бухоро'),(4,'Andijon','andijon,andijan,андижан,андижон'),
(5,'Farg‘ona','fargona,fergana,фаргона,фергана'),(6,'Namangan','namangan,наманган'),
(7,'Jizzax','jizzax,jizzakh,джизак,жиззах'),(8,'Sirdaryo','sirdaryo,syrdarya,сырдарья,сирдарё'),
(9,'Navoiy','navoiy,navoi,навои,навоий'),(10,'Qashqadaryo','qashqadaryo,kashkadarya,кашкадарья,қашқадарё'),
(11,'Surxondaryo','surxondaryo,surkhondaryo,сурхандарья,сурхондарё'),(12,'Xorazm','xorazm,khorezm,хорезм,хоразм'),
(13,'Qoraqalpog‘iston','qoraqalpogiston,karakalpakstan,каракалпакстан,қорақалпоғистон');
SELECT setval(pg_get_serial_sequence('regions','id'),13);
INSERT INTO regions(name,parent_id,aliases) VALUES
('Urgut',2,'urgut,ургут'),('Kattaqo‘rg‘on',2,'kattaqorgon,каттакурган,каттақўрғон'),('Qarshi',10,'qarshi,karshi,карши,қарши'),
('Termiz',11,'termiz,termez,термез,термиз'),('Urganch',12,'urganch,urgench,ургенч,урганч'),('Nukus',13,'nukus,нукус'),
('Qo‘qon',5,'qoqon,kokand,коканд,қўқон'),('Marg‘ilon',5,'margilon,margilan,маргилан,марғилон'),('Guliston',8,'guliston,gulistan,гулистан,гулистон'),
('Chirchiq',1,'chirchiq,chirchik,чирчик,чирчиқ');
SELECT setval(pg_get_serial_sequence('regions','id'),(SELECT max(id) FROM regions));
