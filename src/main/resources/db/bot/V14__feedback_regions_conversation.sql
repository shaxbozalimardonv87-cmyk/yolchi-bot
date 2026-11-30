ALTER TABLE reviews ADD COLUMN predicted_category text, ADD COLUMN predicted_reason text;
CREATE TABLE filter_feedback (
  message_id uuid NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
  revision bigint NOT NULL, predicted_category text, predicted_reason text,
  final_category text NOT NULL, actor bigint NOT NULL, decided_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(message_id,revision)
);
CREATE INDEX filter_feedback_time ON filter_feedback(decided_at);
-- Historical outcomes are useful, but their overwritten predictions must not be invented.
INSERT INTO filter_feedback(message_id,revision,final_category,actor,decided_at)
SELECT r.message_id,r.revision,m.category,r.decided_by,r.decided_at FROM reviews r JOIN messages m ON m.id=r.message_id
WHERE r.state IN ('APPROVED','REJECTED') AND m.revision=r.revision AND r.decided_by IS NOT NULL;
CREATE TABLE conversation_links (
  message_id uuid PRIMARY KEY REFERENCES messages(id) ON DELETE CASCADE,
  parent_id uuid NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
  same_author boolean NOT NULL, delivery_revision bigint, CHECK(message_id<>parent_id)
);
-- Match administrative parents by name rather than assuming IDs in user-managed data.
DO $$
DECLARE city bigint; sam bigint; urgut bigint; item record; parent bigint; found bigint;
BEGIN
 SELECT id INTO city FROM regions WHERE lower(name)='toshkent' AND parent_id IS NULL ORDER BY id LIMIT 1;
 SELECT id INTO sam FROM regions WHERE lower(name)='samarqand' AND parent_id IS NULL ORDER BY id LIMIT 1;
 SELECT id INTO urgut FROM regions WHERE lower(name)='urgut' ORDER BY id LIMIT 1;
 FOR item IN SELECT * FROM (VALUES
   ('Chilonzor','city','chilonzor,chilanzar,чилонзор,чиланзар'),
   ('Qo‘yliq','city','qoyliq,quyliq,kuylyuk,куйлюк,қўйлиқ'),
   ('Toyloq','sam','toyloq,tayloq,taylok,toyloq,тойлоқ,тайлок,тайлоқ'),
   ('Jartepa','urgut','jartepa,jartipa,жартепа,жартипа'),
   ('Chumchuqli','urgut','chumchuqli,chumchukli,чумчуқли,чумчукли'),
   ('Muminobod','urgut','muminobod,mumunobod,mominobod,муминобод,мўминобод'),
   ('Terak','urgut','terak,терак')
 ) AS seed(name,parent_kind,aliases)
 LOOP
   parent:=CASE item.parent_kind WHEN 'city' THEN city WHEN 'sam' THEN sam ELSE urgut END;
   IF parent IS NULL THEN CONTINUE; END IF;
   SELECT id INTO found FROM regions WHERE lower(name)=lower(item.name) AND parent_id=parent ORDER BY id LIMIT 1;
   IF found IS NULL THEN
     INSERT INTO regions(name,parent_id,aliases) VALUES(item.name,parent,item.aliases) RETURNING id INTO found;
   ELSE
     UPDATE regions SET aliases=(SELECT string_agg(DISTINCT trim(a),',' ORDER BY trim(a)) FROM unnest(string_to_array(regions.aliases||','||item.aliases,',')) a WHERE trim(a)<>'') WHERE id=found;
   END IF;
 END LOOP;
 -- Jartepa gets its own child record, so its old Urgut alias must not create an ambiguity.
 IF urgut IS NOT NULL AND EXISTS(SELECT 1 FROM regions WHERE name='Jartepa' AND parent_id=urgut) THEN
   UPDATE regions SET aliases=coalesce((SELECT string_agg(a,',') FROM unnest(string_to_array(aliases,',')) a
      WHERE lower(trim(a)) NOT IN ('jartepa','jartipa','жартепа','жартипа')),'') WHERE id=urgut;
 END IF;
END $$;
