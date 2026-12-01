import React, {
  useState,
  useEffect,
  useCallback,
  useRef,
  useId,
  FormEvent,
} from "react";
import { createRoot } from "react-dom/client";
import { api, setToken, can, stamp, labels, Actor, Row, Page } from "./api";
import { AuditRange, auditQuery, emptyAuditFilter } from "./AuditRange";
import "./style.css";
const navigation = [
  ["dashboard", "Umumiy holat", "◉", "admin"],
  ["reviews", "Tekshirish", "◇", "read"],
  ["filterchecks", "Filtr nazorati", "✓", "admin"],
  ["requests", "Mijoz so‘rovlari", "↗", "read"],
  ["sources", "Manba guruhlar", "▤", "admin"],
  ["routes", "Yo‘nalishlar", "⇄", "read"],
  ["deliveries", "Yuborish navbati", "≋", "admin"],
  ["accounts", "Userbot", "◎", "super"],
  ["team", "Jamoa", "♧", "super"],
  ["rules", "Filtr qoidalari", "⊞", "admin"],
  ["regions", "Hududlar", "⌖", "admin"],
  ["settings", "Sozlamalar", "⚙", "destinations"],
  ["alerts", "Ogohlantirishlar", "△", "super"],
  ["audit", "Amallar tarixi", "◷", "super"],
];
const ruleFields = [
  ['customer','Mijoz iboralari','mashina kerak\ntaksi kerak'],
  ['driver','Haydovchi iboralari','odam kerak\njoy bor'],
  ['cancel','Bekor qilish iboralari','mashina topdim\nkerak emas'],
  ['advertisement','Reklama iboralari','reklama\nchegirma'],
  ['spam','Spam belgilari','https://\nt.me/'],
];
const builtInRules = [
  ['Mijoz so‘rovlari', 'Yo‘nalish va yo‘lovchi yoki pochta ehtiyoji; mashina yoki joy so‘rash.', 'mashina kerak · taksi bormi · 1 kishi bor · pochta yuboraman · pochta jo‘nataman'],
  ['Haydovchi takliflari', 'Yo‘lovchi yoki pochta olish, bo‘sh joy, mashina va xizmat takliflari.', 'odam olaman · pochta bo‘lsa olamiz · joyimiz bor · mashinam tayyor · mijoz vaqtiga qarab yuramiz'],
  ['Reklama', 'Ish va daromad e’lonlari, guruhga odam qo‘shish talabi hamda taksi xizmatini targ‘ib qilish.', 'ishga taklif · daromad · работа va заработок · buyurtmangizni haydovchilarga yetkazamiz'],
  ['Boshqa xabarlar', 'Faqat telefon raqami, moderatsiya bildirishnomasi yoki avvalgi buyurtma holati kabi xabarlar.', 'mute qilindi · buyurtma olindi'],
  ['Yozilish va ma’no', 'Ayrim xato yozilishlar va kirillcha matn hisobga olinadi. Savol, inkor va iqtiboslar tekshiriladi.', 'Toshkint · Toshket · birikishi · mashina bormi? · kerak emas'],
  ['Admin qarorlari', 'Admin belgilagan o‘xshash xabarlar hisobga olinadi; zid holatlar noaniq qoldiriladi.', 'pochta yuboraman / pochta olaman'],
] as const;
const deliveryKinds: Record<string, string> = {
  REQUEST: 'Mijoz so‘rovi', UPDATE: 'So‘rov yangilanishi', ALERT: 'Ogohlantirish',
  MENU: 'Boshqaruv menyusi', PICK_PERSON: 'Odam tanlash', PICK_DESTINATION: 'Guruh tanlash',
};
const deliveryReasons: Record<string, string> = {
  SUPERSEDED_PILOT_ALERT: 'Eski sinov bildirishnomasi bekor qilingan',
  OPERATOR_REVIEWED: 'Tekshirildi va yopildi',
  PROCESS_INTERRUPTED: 'Bot ishlashi uzildi, yuborilganini tekshiring',
  UNCONFIRMED_RESPONSE: 'Telegram yetkazilganini tasdiqlamadi',
  RATE_LIMIT: 'Telegram yuborish limitini kutmoqda',
  TELEGRAM_400: 'Telegram xabarni qabul qilmadi',
  TELEGRAM_401: 'Botning Telegramga kirishida muammo',
  TELEGRAM_403: 'Botga chatda yozish ruxsati yo‘q',
  PROFILE_LINK_UNAVAILABLE: 'Telegram profil havolasini qabul qilmadi; manba xabariga havola bilan qayta yuboriladi',
  TELEGRAM_404: 'Telegram chat yoki xabarni topmadi',
};
const auditActions: Record<string, string> = {
  SOURCE_SAVE: 'Manba guruhi saqlandi', MONITORING_ON: 'Kuzatuv yoqildi', MONITORING_OFF: 'Kuzatuv to‘xtatildi',
  ROUTE_CREATE: 'Yo‘nalish qo‘shildi', DESTINATION_REPLACE: 'Haydovchilar guruhi almashtirildi',
  REGION_CREATE: 'Hudud qo‘shildi', REGION_EDIT: 'Hudud tahrirlandi', REGION_DELETE: 'Hudud o‘chirildi',
  TEAM_CHANGE: 'Jamoa a’zosi yoki ruxsati o‘zgardi', SETTING_CHANGE: 'Sozlama o‘zgartirildi',
  MINI_APP_RECOVERY: 'Mini App’ni tiklash so‘raldi',
  USERBOT_RECONNECT: 'Userbotni qayta ulash boshlandi', REVIEW_LABEL: 'Xabarga belgi qo‘yildi',
  REVIEW_APPROVE: 'Xabar mijoz so‘rovi deb tasdiqlandi', REVIEW_REJECT: 'Xabar rad etildi',
  REVIEW_DRIVER_OFFER: 'Xabar haydovchiniki deb belgilandi', REVIEW_ADVERTISEMENT: 'Xabar reklama deb belgilandi', REVIEW_OTHER: 'Xabar boshqa tur deb belgilandi',
  DELIVERY_confirmed_seen: 'Yetkazilgani tasdiqlandi', DELIVERY_confirmed_sent: 'Yetkazilgani tasdiqlandi',
  DELIVERY_retry_confirmed_unsent: 'Qayta yuborishga qo‘yildi', DELIVERY_cancel: 'Yuborish bekor qilindi',
  DELIVERY_reviewed: 'Yetkazish tekshirildi va yopildi',
  RULE_ADD: 'Yangi iboralar qo‘shildi', RULE_DRAFT: 'Qoida loyihasi saqlandi',
  RULE_VALIDATE: 'Qoidalar misollarda tekshirildi', RULE_ACTIVATE: 'Qoida versiyasi yoqildi',
};
function deliveryReason(row: Row) {
  if (row.blocker_state === 'UNKNOWN') return 'Bog‘liq xabar tekshirilishini kutmoqda';
  if (row.blocker_state === 'BLOCKED_PERMISSION') return 'Bog‘liq xabarning yozish ruxsati tiklanishini kutmoqda';
  if (row.blocker_state === 'SENDING') return 'Oldingi xabar yuborilishini kutmoqda';
  if (row.waiting_until && new Date(row.waiting_until).getTime() > Date.now())
    return `${stamp(row.waiting_until)} dan keyin yuborishga urinadi`;
  if (row.error) return deliveryReasons[row.error] || 'Yuborishda muammo yuz berdi';
  if (row.state === 'PENDING') return 'Yuborish tartibi yoki limitini kutmoqda';
  return '—';
}
function alertDestination(code: string): [string, string] | undefined {
  if (code.startsWith('source_') || code.startsWith('recovery_')) return ['sources', 'Manba guruhlariga o‘tish'];
  if (code.startsWith('destination_') || ['unknown_delivery', 'delivery_invalid', 'publisher', 'edit_worker', 'admin_bot'].includes(code))
    return ['deliveries', 'Yuborish navbatiga o‘tish'];
  if (['userbot', 'ingest_recovery', 'ingest_capacity', 'ingress_worker'].includes(code)) return ['accounts', 'Userbotga o‘tish'];
  if (code === 'fallback_missing') return ['settings', 'Sozlamalarga o‘tish'];
}
function Badge({ value }: { value: string }) {
  return (
    <span className={"badge " + value.toLowerCase()}>
      {labels[value] || value}
    </span>
  );
}
function Empty({
  children = "Hozircha ma’lumot yo‘q",
}: {
  children?: React.ReactNode;
}) {
  return (
    <div className="empty">
      <span>○</span>
      <h3>{children}</h3>
      <p>Yangi ma’lumot kelganda shu yerda ko‘rinadi.</p>
    </div>
  );
}
function Field({
  label,
  children,
}: {
  label: string;
  children: React.ReactNode;
}) {
  const id = useId();
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      {React.isValidElement<{id?: string}>(children) ? React.cloneElement(children, {id}) : children}
    </div>
  );
}
function App() {
  const generation = useRef(0);
  const refreshRef = useRef<null | (() => Promise<void>)>(null);
  const navigationRef = useRef<HTMLElement>(null);
  const regionParentId = useId();
  const [actor, setActor] = useState<Actor | null>(null),
    [loginError, setLoginError] = useState(""),
    [tab, setTab] = useState("dashboard"),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [notice, setNotice] = useState(""),
    [data, setData] = useState<Row[]>([]),
    [dashboard, setDashboard] = useState<Row>({}),
    [offset, setOffset] = useState(0),
    [more, setMore] = useState(false),
    [dialog, setDialog] = useState<string | null>(null),
    [selected, setSelected] = useState<Row | null>(null),
    [regions, setRegions] = useState<Row[]>([]),
    [routes, setRoutes] = useState<Row[]>([]),
    [detail, setDetail] = useState<Row | null>(null),
    [queue, setQueue] = useState<Row[]>([]),
    [deliveryPreview, setDeliveryPreview] = useState<Row | null>(null),
    [previewError, setPreviewError] = useState(''),
    [auditFilter, setAuditFilter] = useState(emptyAuditFilter),
    [deliveryFilter, setDeliveryFilter] = useState(''),
    [regionParent, setRegionParent] = useState(''),
    [provinceOpen, setProvinceOpen] = useState(false),
    [provinceName, setProvinceName] = useState(''),
    [provinceAliases, setProvinceAliases] = useState(''),
    [provinceBusy, setProvinceBusy] = useState(false),
    [manualParts, setManualParts] = useState(0),
    [groups,setGroups]=useState<Row[]>([]),
    [groupsError,setGroupsError]=useState(''),
    [groupChoice,setGroupChoice]=useState(''),
    [sourceQuery, setSourceQuery] = useState(''),
    [sourceSearchBusy, setSourceSearchBusy] = useState(false),
    [pickerItems, setPickerItems] = useState<Row[]>([]),
    [pickerBot, setPickerBot] = useState(''),
    [pickerError, setPickerError] = useState(''),
    [pickerRefresh, setPickerRefresh] = useState(0),
    [ruleInput, setRuleInput] = useState<Record<string, string>>({}),
    [ruleChecks, setRuleChecks] = useState<Row[]>([]),
    [ruleCheckError, setRuleCheckError] = useState(''),
    [ruleCheckBusy, setRuleCheckBusy] = useState(false);
  useEffect(() => {
    const nav = navigationRef.current;
    const active = nav?.querySelector('[aria-current="page"]');
    if (!nav || !active || !window.matchMedia('(max-width: 700px)').matches) return;
    const menu = nav.getBoundingClientRect();
    const item = active.getBoundingClientRect();
    if (item.left < menu.left || item.right > menu.right)
      nav.scrollLeft += item.left - menu.left - (nav.clientWidth - item.width) / 2;
  }, [tab, actor]);
  useEffect(() => {
    if (!dialog) return;
    const previous = document.activeElement as HTMLElement | null;
    const modal = document.querySelector<HTMLElement>('[role="dialog"]');
    const controls = () => Array.from(modal?.querySelectorAll<HTMLElement>('button:not([disabled]),input,select,textarea,a[href]') || []);
    (modal?.querySelector<HTMLElement>('input,select,textarea') || controls()[0])?.focus();
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') { event.preventDefault(); setDialog(null); }
      if (event.key === 'Tab') {
        const items = controls();
        if (event.shiftKey && document.activeElement === items[0]) { event.preventDefault(); items.at(-1)?.focus(); }
        else if (!event.shiftKey && document.activeElement === items.at(-1)) { event.preventDefault(); items[0]?.focus(); }
      }
    };
    document.addEventListener('keydown', onKey);
    return () => { document.removeEventListener('keydown', onKey); if (previous?.isConnected) previous.focus(); };
  }, [dialog]);
  const refresh = useCallback(async () => {
    if (!actor) return;
    const currentGeneration = ++generation.current;
    setBusy(true);
    setError("");
    try {
      if (tab === "dashboard") {
        const value = await api("/dashboard");
        if (currentGeneration !== generation.current) return;
        setDashboard(value);
      } else {
        const params = new URLSearchParams({ offset: String(offset) });
        if (tab === "audit") {
          const range = auditQuery(auditFilter);
          if (range) for (const [name, value] of Object.entries(range)) params.set(name, value);
        }
        if (tab === "deliveries" && deliveryFilter) params.set('deliveryState', deliveryFilter);
        const p = await api<Page>("/" + tab + "?" + params);
        if (currentGeneration !== generation.current) return;
        setData(p.items);
        setMore(p.hasMore);
      }
      if (tab === "deliveries") {
        const q = await api<Page>("/queues");
        if (currentGeneration === generation.current) setQueue(q.items);
      }
    } catch (e) {
      if (currentGeneration === generation.current) setError((e as Error).message);
    } finally {
      if (currentGeneration === generation.current) setBusy(false);
    }
  }, [actor, tab, offset, auditFilter, deliveryFilter]);
  refreshRef.current = refresh;
  useEffect(() => {
    if ((dialog !== "resolve" && dialog !== "delivery") || !selected?.id) return;
    let cancelled = false;
    api<Row>("/deliveries/" + selected.id)
      .then(row => { if (!cancelled) setDeliveryPreview(row); })
      .catch(e => { if (!cancelled) setPreviewError(e.message); });
    return () => { cancelled = true; };
  }, [dialog, selected]);
  useEffect(() => {
    if (dialog !== 'rule') return;
    let cancelled = false;
    const rules = Object.fromEntries(ruleFields.map(([key]) => [key, (ruleInput[key] || '').split(/\r?\n/).map(x => x.trim()).filter(Boolean)]));
    if (!Object.values(rules).some(lines => lines.length)) { setRuleChecks([]); setRuleCheckError(''); setRuleCheckBusy(false); return; }
    setRuleCheckBusy(true); setRuleChecks([]); setRuleCheckError('');
    const timer = window.setTimeout(() => {
      api<{items: Row[]}>('/rules/check', 'POST', {rules})
        .then(result => { if (!cancelled) setRuleChecks(result.items); })
        .catch(e => { if (!cancelled) setRuleCheckError(e.message); })
        .finally(() => { if (!cancelled) setRuleCheckBusy(false); });
    }, 450);
    return () => { cancelled = true; window.clearTimeout(timer); };
  }, [dialog, ruleInput]);
  useEffect(() => {
    const tg = window.Telegram?.WebApp;
    tg?.ready();
    tg?.expand();
    tg?.setHeaderColor?.("#123d35");
    if (!tg?.initData) {
      setLoginError(
        "Boshqaruvni Telegram’dagi Yolchi Bot tugmasi orqali oching.",
      );
      return;
    }
    api<{ token: string; actor: Actor }>("/auth", "POST", {
      initData: tg.initData,
    })
      .then((result) => {
        setToken(result.token);
        setActor(result.actor);
        if (result.actor.role === "MODERATOR") setTab("reviews");
      })
      .catch((e) => setLoginError(e.message));
  }, []);
  useEffect(() => {
    void refresh();
  }, [refresh]);
  useEffect(() => {
    if (!actor) return;
    Promise.all([allRows("/regions"), allRows("/routes")])
      .then(([r, t]) => {
        setRegions(r);
        setRoutes(t);
      })
      .catch(() => {});
  }, [actor, dialog]);
  useEffect(() => {
    if (!actor) return;
    const destination = dialog === 'route' || dialog === 'destination'
      || (dialog === 'setting' && selected?.key === 'fallback');
    const person = dialog === 'team' && !selected;
    if (!destination && !person) return;
    let cancelled = false;
    setGroupsError('');
    setPickerError('');
    if (destination) api<{items: Row[]}>('/telegram/groups')
      .then(result => { if (!cancelled) setGroups(result.items); })
      .catch(() => { if (!cancelled) setGroupsError('Userbot ro‘yxati olinmadi. Ulanishni tekshirib, ro‘yxatni yangilang.'); });
    if (person || destination) api<{items: Row[]; botUsername: string}>('/telegram/picks/' + (person ? 'person' : 'destination'))
      .then(result => {
        if (cancelled) return;
        setPickerItems(result.items);
        setPickerBot(result.botUsername);
        if (!result.botUsername) setPickerError('Telegram tanlovini ochish uchun bot ulanishini tekshiring.');
      })
      .catch(() => { if (!cancelled) setPickerError('Telegram tanlovi olinmadi. Ro‘yxatni yangilang.'); });
    return () => { cancelled = true; };
  }, [actor, dialog, selected, pickerRefresh]);
  useEffect(() => {
    const query = sourceQuery.trim();
    if (!actor || dialog !== 'source' || selected) {
      setSourceSearchBusy(false);
      return;
    }
    let cancelled = false;
    async function search() {
      setSourceSearchBusy(true);
      try {
        const params = new URLSearchParams({ q: query });
        const { items } = await api<{items: Row[]}>('/telegram/source-groups?' + params);
        if (cancelled) return;
        setGroups(items);
        setGroupsError('');
        setGroupChoice(previous => items.some(group => String(group.chatId) === previous) ? previous : '');
      } catch (error) {
        if (!cancelled) setGroupsError((error as Error).message);
      } finally {
        if (!cancelled) {
          setSourceSearchBusy(false);
          timer = window.setTimeout(search, 15000);
        }
      }
    }
    let timer = window.setTimeout(search, query ? 300 : 0);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [actor, dialog, selected, sourceQuery, pickerRefresh]);
  async function action(path: string, method = "POST", body?: unknown, success = (_: any) => "Saqlandi") {
    setBusy(true);
    setError("");
    try {
      const result = await api(path, method, body);
      setNotice(success(result));
      setDialog(null);
      setSelected(null);
      await refreshRef.current?.();
      return true;
    } catch (e) {
      setError((e as Error).message);
      return false;
    } finally {
      setBusy(false);
    }
  }
  function open(name: string, row?: Row) {
    setSelected(row || null);
    if (name === "rule") { setRuleInput({}); setRuleChecks([]); setRuleCheckError(""); }
    setDialog(name);
    setManualParts(0);
    setDeliveryPreview(null);
    setPreviewError('');
    setRegionParent(String(row?.parent_id ?? ''));
    setProvinceOpen(false);
    setProvinceName('');
    setProvinceAliases('');
    setGroupChoice(String((name === 'destination' ? row?.destination : name === 'setting' ? row?.value : '') || ''));
    setSourceQuery('');
    setGroupsError('');
    setGroups([]);
    setPickerItems([]);
    setPickerBot('');
    setError("");
    setNotice("");
  }
  function chooseTab(id: string, deliveryState = '') {
    if (id === tab && (id !== 'deliveries' || deliveryState === deliveryFilter)) return;
    generation.current++;
    setTab(id);
    setDeliveryFilter(deliveryState);
    setOffset(0);
    setData([]);
    setNotice("");
    setError("");
  }
  async function saveProvince() {
    if (provinceBusy) return;
    if (!provinceName.trim()) { setError('Viloyat nomini kiriting'); return; }
    setProvinceBusy(true);
    setError('');
    try {
      const province = await api<Row>('/regions', 'POST', {
        name: provinceName, parentId: null, aliases: provinceAliases,
      });
      setRegions(rows => [...rows.filter(r => r.id !== province.id), province]
        .sort((a, b) => a.name.localeCompare(b.name, 'uz')));
      setRegionParent(String(province.id));
      setProvinceOpen(false);
      await refresh();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setProvinceBusy(false);
    }
  }
  async function showRequest(row: Row) {
    try {
      setDetail(await api("/requests/" + row.id));
      setDialog("detail");
    } catch (e) {
      setError((e as Error).message);
    }
  }
  function resolveDelivery(row: Row, resolution: string) {
    const messages: Record<string, string> = {
      confirmed_seen: "Yetkazilgani tasdiqlandi",
      retry_confirmed_unsent: "Qayta yuborish navbatiga qo‘yildi",
      cancel: "Yuborish bekor qilindi",
    };
    return action("/deliveries/" + row.id + "/resolve", "POST", {
      action: resolution,
      version: row.version,
    }, () => messages[resolution]);
  }
  function deliveryActions(row: Row) {
    return (
      <div className="delivery-decisions" role="group" aria-label="Yetkazish bo‘yicha qaror">
        <button type="button" className="secondary" data-tone="positive" disabled={busy}
          title="Telegram’da ko‘rdim — yetkazilgani tasdiqlandi"
          onClick={() => void resolveDelivery(row, "confirmed_seen")}>
          Yuborilgan
        </button>
        <button type="button" className="secondary" data-tone="edit" disabled={busy}
          title="Telegram’da yo‘qligini tekshirdim — qayta yuborish"
          onClick={() => void resolveDelivery(row, "retry_confirmed_unsent")}>
          Qayta yuborish
        </button>
        <button type="button" className="secondary" data-tone="danger" disabled={busy}
          onClick={() => void resolveDelivery(row, "cancel")}>
          Yuborishni bekor qilish
        </button>
      </div>
    );
  }
  function decideReview(row: Row, approve: boolean, routeId: number | null = null, trips: Row[] = [], category = "CUSTOMER_REQUEST") {
    return action("/reviews/" + row.id + "/decision", "POST", {
      revision: row.revision,
      approve,
      category,
      routeId,
      trips,
    }, () => approve ? "Mijoz so‘rovi tasdiqlandi" : "Xabar tekshiruvdan olib tashlandi");
  }
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const f = new FormData(event.currentTarget);
    const get = (k: string) => String(f.get(k) || "");
    const n = (k: string) => Number(get(k));
    switch (dialog) {
      case "source":
        await action("/sources", "POST", {
          chatId: n("chatId"),
          routeId: get("routeId") ? n("routeId") : null,
          accountId: 1,
        });
        break;
      case "route":
        await action("/routes", "POST", {
          a: n("a"),
          b: n("b"),
          destination: n("destination"),
        });
        break;
      case "destination":
        await action("/routes/" + selected?.id + "/destination", "PUT", {
          chatId: n("chatId"),
          version: selected?.version,
        });
        break;
      case "region":
        if (provinceOpen) { await saveProvince(); break; }
        await action(selected ? "/regions/" + selected.id : "/regions", selected ? "PUT" : "POST", {
          name: get("name"),
          parentId: get("parentId") ? n("parentId") : null,
          aliases: get("aliases"),
        });
        break;
      case "regionDelete":
        await action("/regions/" + selected?.id, "DELETE", undefined, () => "Hudud o‘chirildi");
        break;
      case "team":
        await action("/team", "POST", {
          userId: n("userId"),
          role: get("role"),
          active: f.has("active"),
          manageDestinations: f.has("manageDestinations"),
        });
        break;
      case "setting":
        await action("/settings/" + selected?.key, "PUT", {
          value: get("value"),
        });
        break;
      case "review":
        if (!selected) break;
        await decideReview(selected, true, get("routeId") ? n("routeId") : null,
          Array.from({ length: manualParts }, (_, i) => ({
            origin: get("origin" + i) ? n("origin" + i) : null,
            destination: get("destination" + i) ? n("destination" + i) : null,
            passengers: get("passengers" + i) ? n("passengers" + i) : null,
            time: get("time" + i) || null,
          })),
        );
        break;
      case "rule":
        await action("/rules/add", "POST", {
          rules: Object.fromEntries(ruleFields.map(([key]) => [key, get(key).split(/\r?\n/).map(x => x.trim()).filter(Boolean)])),
        }, result => result.added
          ? `${result.added} ta yangi ibora qo‘shildi.${result.duplicates ? ` ${result.duplicates} ta ibora ro‘yxatda bor edi.` : ''}`
          : 'Bu iboralar ro‘yxatda bor.');
        break;
    }
  }
  function regionSelect(name: string, optional = false) {
    return (
      <select name={name} required={!optional}>
        <option value="">{optional ? "Tanlanmagan" : "Hududni tanlang"}</option>
        {regions.map((r) => (
          <option key={r.id} value={r.id}>
            {r.name}
            {r.parent_name ? " · " + r.parent_name : ""}
          </option>
        ))}
      </select>
    );
  }
  function routeSelect() {
    return (
      <select name="routeId" defaultValue={selected?.route_id || ""}>
        <option value="">Matndan aniqlash / zaxira</option>
        {routes.map((r) => (
          <option key={r.id} value={r.id}>
            {r.origin} ↔ {r.destination_name}
          </option>
        ))}
      </select>
    );
  }
  function telegramPicker(kind: 'person' | 'destination') {
    const link = `https://t.me/${pickerBot}?start=pick_${kind}`;
    return <>
      {pickerBot && <p className="hint">
        <a href={link} onClick={e => {
          const tg = window.Telegram?.WebApp;
          if (tg?.openTelegramLink) { e.preventDefault(); tg.openTelegramLink(link); }
        }}>{kind === 'person' ? 'Odamni Telegram’da tanlash' : 'Guruhni Telegram’da tanlash'}</a>
        {' · '}Bot chatida tanlang, keyin bu yerdagi ro‘yxatni yangilang.
      </p>}
      {pickerError && <p className="hint" role="status">{pickerError}</p>}
    </>;
  }
  function refreshPicker() {
    return <button type="button" className="secondary" onClick={() => setPickerRefresh(x => x + 1)}>Ro‘yxatni yangilash</button>;
  }
  function groupField(name: string, current?: { id: string; title: string }) {
    const source = dialog === 'source';
    const options = new Map(groups.map(g => [String(g.chatId), String(g.title)]));
    if (!source) for (const pick of pickerItems) options.set(String(pick.id), `${pick.title} (Telegram’da tanlangan)`);
    if (current?.id && !options.has(current.id)) options.set(current.id, current.title);
    return <>
      {source && <Field label="Guruh nomi yoki @username">
        <input type="search" maxLength={128} value={sourceQuery} placeholder="Qidirish (ixtiyoriy)"
          onChange={e => {
            setSourceQuery(e.target.value);
            setGroupChoice('');
            setGroups([]);
            setGroupsError('');
          }} />
      </Field>}
      <Field label="Telegram guruhini tanlang">
        <select name={name} required value={groupChoice} onChange={e => setGroupChoice(e.target.value)}>
          <option value="">{source && options.size === 0
            ? sourceSearchBusy ? 'Yuklanmoqda…' : 'Guruh topilmadi'
            : 'Guruhni tanlang'}</option>
          {[...options].map(([id, title]) => <option key={id} value={id}>{title}</option>)}
        </select>
      </Field>
      <p className="hint">{source
        ? 'Userbot a’zo bo‘lgan, manbaga qo‘shilmagan barcha guruhlar ko‘rinadi. Qidirish ixtiyoriy. Ro‘yxat avtomatik yangilanadi.'
        : 'Guruh ko‘rinmasa, botni unga qo‘shing va Telegram orqali tanlang.'}</p>
      {!source && telegramPicker('destination')}
      {groupsError && <p className="hint" role="status">{groupsError}</p>}
      {source ? <button type="button" className="secondary" disabled={sourceSearchBusy}
        onClick={() => setPickerRefresh(x => x + 1)}>Ro‘yxatni yangilash</button> : refreshPicker()}
    </>;
  }
  if (!actor)
    return (
      <main className="login">
        <div className="brandmark">y</div>
        <h1>Yolchi</h1>
        <p className="eyebrow">BOSHQARUV MARKAZI</p>
        <div className="login-message">
          {loginError || "Telegram orqali kirilmoqda…"}
        </div>
      </main>
    );
  const current = navigation.find((n) => n[0] === tab)!;
  return (
    <div className="shell">
      <aside>
        <div className="brand">
          <span className="brandmark">y</span>
          <div>
            yolchi<small>Boshqaruv markazi</small>
          </div>
        </div>
        <nav ref={navigationRef} aria-label="Sahifalar">
          {navigation
            .filter((n) => can(actor, n[3]))
            .map((n) => (
              <button
                key={n[0]}
                className={tab === n[0] ? "active" : ""}
                aria-current={tab===n[0]?"page":undefined}
                onClick={() => chooseTab(n[0])}
              >
                <span aria-hidden="true">{n[2]}</span>
                {n[1]}
              </button>
            ))}
        </nav>
        <div className="profile">
          <span className="avatar">{actor.role === "OWNER" ? "E" : "A"}</span>
          <div>
            {labels[actor.role]}
          </div>
          <button
            aria-label="Chiqish"
            onClick={async () => {
              await api("/logout", "POST");
              setToken("");
              setActor(null);
              setLoginError(
                "Sessiya yopildi. Qayta kirish uchun Mini App’ni qayta oching.",
              );
            }}
          >
            ↪
          </button>
        </div>
      </aside>
      <main>
        <header>
          <div>
            <p className="eyebrow">YOLCHI / {current[1].toUpperCase()}</p>
            <h1>{current[1]}</h1>
            <p className="subtitle">
              {tab === "dashboard"
                ? "Mijozlar oqimi va tizim holati bir joyda."
                : tab === "reviews"
                  ? "Noaniq xabarlarni ko‘rib chiqing va qaror bering."
                  : tab === "alerts"
                    ? "Tizimdagi muammolar va ularni hal qilish yo‘llari."
                  : tab === "deliveries"
                    ? "Xabarlarning yuborilish holati va kutish sabablari."
                  : "Telegram guruhlaringizni boshqaring."}
            </p>
          </div>
          <button
            className="secondary"
            aria-label="Yangilash"
            disabled={busy}
            onClick={() => void refresh()}
          >
            ↻ <span>Yangilash</span>
          </button>
        </header>
        {error && (
          <div role="alert" className="banner error">
            {error}
            <button onClick={() => setError("")}>×</button>
          </div>
        )}
        {notice && (
          <div role="status" className="banner success">
            {notice}
            <button onClick={() => setNotice("")}>×</button>
          </div>
        )}
        {tab === "dashboard" ? (
          <>
            <div className="metrics">
              {[
                [
                  "Faol manbalar",
                  dashboard.activeSources ?? "—",
                  "Jami " + (dashboard.sources ?? 0) + " ta guruh",
                ],
                [
                  "Mijoz so‘rovlari",
                  dashboard.requests ?? "—",
                  "Aniqlangan so‘rovlar",
                ],
                [
                  "Admin tekshiruvida",
                  dashboard.reviews ?? "—",
                  "Qaror kutilmoqda",
                ],
                [
                  "Yuborish navbati",
                  dashboard.queue ?? "—",
                  "Yetkazilishi kutilmoqda",
                ],
              ].map(([label, value, note]) => (
                <article className="metric" key={label}>
                  <span>{label}</span>
                  <strong>{value}</strong>
                  <small>{note}</small>
                </article>
              ))}
            </div>
            <div className="dashboard-grid">
              <section className="panel">
                <div className="panel-title">
                  <h2>Bugungi xabarlar</h2>
                  <span className="muted">Oxirgi 24 soat</span>
                </div>
                {dashboard.categories?.length ? (
                  dashboard.categories.map((row: Row) => (
                    <div className="bar-row" key={row.category}>
                      <span>{labels[row.category]}</span>
                      <div className="bar">
                        <i
                          style={{
                            width:
                              Math.max(
                                3,
                                (100 * row.count) /
                                  Math.max(
                                    1,
                                    ...dashboard.categories.map(
                                      (x: Row) => x.count,
                                    ),
                                  ),
                              ) + "%",
                          }}
                        />
                      </div>
                      <b>{row.count}</b>
                    </div>
                  ))
                ) : (
                  <Empty />
                )}
              </section>
              <section className="panel">
                <h2>Yetkazish holati</h2>
                {dashboard.deliveries?.map((row: Row) => (
                  <div className="stat-row" key={row.state}>
                    <Badge value={row.state} />
                    <b>{row.count}</b>
                  </div>
                ))}
                <div className="stat-row">
                  <span>Birlashtirilgan takrorlar</span>
                  <b>{dashboard.duplicates ?? 0}</b>
                </div>
              </section>
            </div>
            {dashboard.filterStats && <section className="panel" aria-label="Filtr sifati">
              <div className="panel-title"><h2>Filtr sifati</h2><span className="muted">Oxirgi 30 kun · admin baholari</span></div>
              <div className="feedback-metrics">
                {[
                  ['Admin baholagan',dashboard.filterStats.totals.reviewed],
                  ['Admin o‘rgatgan namunalar',dashboard.filterStats.learning?.admin_examples],
                  ['Gemini kuzatuvidagi namunalar',dashboard.filterStats.learning?.gemini_examples],
                  ['Gemini o‘rgatgan qoliplar',dashboard.filterStats.learning?.gemini_patterns],
                  ['Gemini qolipi bilan ajratilgan',dashboard.filterStats.learning?.gemini_applied],
                  ['Mijoz deb tasdiqlangan',dashboard.filterStats.totals.customers],
                  ['Haydovchi deb belgilangan',dashboard.filterStats.totals.drivers],
                  ['Reklama deb belgilangan',dashboard.filterStats.totals.advertisements],
                  ['Avtomatik mijoz xatosi',dashboard.filterStats.totals.false_customers],
                  ['Baholangan avtomatik mijoz',dashboard.filterStats.totals.audited_customers],
                ].map(([label,value])=><div className="feedback-metric" key={String(label)}><span>{label}</span><strong>{value??0}</strong></div>)}
              </div>
              <p className="muted">Gemini qolipi kamida 3 foydalanuvchi va 2 manbada mos kelganda ishlaydi; 30 kun hisoblanadi. Bu aniqlik foizi emas.</p>
              <p className="muted">Noaniq xabarni mijoz deb tasdiqlash filtr xatosidan alohida hisoblanadi. Bu barcha xabarlarning aniqlik foizi emas.</p>
              <div className="stat-row"><span>Noaniqdan mijoz deb tasdiqlangan</span><b>{dashboard.filterStats.totals.confirmed_uncertain_customers??0}</b></div>
              <div className="stat-row"><span>Noaniqdan mijoz emas deb belgilangan</span><b>{dashboard.filterStats.totals.rejected_uncertain??0}</b></div>
              {dashboard.filterStats.totals.historical_unknown>0 && <p className="muted">{dashboard.filterStats.totals.historical_unknown} ta eski qarorda dastlabki taxmin saqlanmagan.</p>}
              {dashboard.filterStats.reasons?.length>0 && <details><summary>Ko‘p tekshirilgan sabablar</summary>
                {dashboard.filterStats.reasons.map((reason:Row)=><div className="stat-row" key={reason.reason}><span>{reason.reason}</span><b>{reason.count}</b></div>)}
              </details>}
            </section>}
            {(can(actor, "super") || dashboard.telegramConfigured === false) && <section className="panel">
              <h2>E’tibor talab qiladi</h2>
              {can(actor, "super") && (dashboard.alerts?.length ? (
                dashboard.alerts.map((a: Row) => (
                  <div className="alert-row" key={a.id}>
                    <span className="alert-icon">!</span>
                    <div>
                      <strong>{a.summary}</strong>
                      <small>{stamp(a.updated_at)}</small>
                    </div>
                  </div>
                ))
              ) : (
                <p className="muted">Faol ogohlantirishlar yo‘q.</p>
              ))}
              {!dashboard.telegramConfigured && (
                <p className="hint">
                  Telegram tokeni hali ulanmagan. Guruhlarga yuborish
                  yoqilmagan.
                </p>
              )}
            </section>}
          </>
        ) : (
          <>
            {tab === "audit" && <AuditRange value={auditFilter} onChange={range => {
              setOffset(0);
              setAuditFilter(range);
            }} />}
            <div className="toolbar">
              <span>
                {busy
                  ? "Yuklanmoqda…"
                  : `${offset + 1}–${offset + data.length} yozuv`}
              </span>
              <div>
                {tab === "sources" && (
                  <button onClick={() => open("source")}>
                    + Manba qo‘shish
                  </button>
                )}
                {tab === "routes" && can(actor, "destinations") && (
                  <button onClick={() => open("route")}>
                    + Yo‘nalish qo‘shish
                  </button>
                )}
                {tab === "regions" && (
                  <button onClick={() => open("region")}>
                    + Hudud qo‘shish
                  </button>
                )}
                {tab === "team" && (
                  <button onClick={() => open("team")}>
                    + Jamoaga qo‘shish
                  </button>
                )}
                {tab === "rules" && (<>
                  <button className="secondary" onClick={() => open("builtInRules")}>Ichki qoidalarni ko‘rish</button>
                  <button onClick={() => open("rule")}>+ Ibora qo‘shish</button>
                </>)}
                {tab === "accounts" && (
                  <button
                    disabled={busy}
                    onClick={() => void action("/userbot/reconnect")}
                  >
                    Qayta ulash
                  </button>
                )}
              </div>
            </div>
            {tab === "deliveries" && <>
              <div className="delivery-filters" role="group" aria-label="Yuborish navbati filtri">
                <button type="button" className={deliveryFilter ? "secondary" : ""}
                  aria-pressed={!deliveryFilter} onClick={() => chooseTab('deliveries')}>
                  Hammasini ko‘rish
                </button>
                <button type="button" className={deliveryFilter === 'REVIEW' ? "" : "secondary"}
                  aria-pressed={deliveryFilter === 'REVIEW'} onClick={() => chooseTab('deliveries', 'REVIEW')}>
                  Tekshirish kerak
                </button>
                {can(actor, "super") && (
                  <button type="button" disabled={busy}
                    title="Tekshiruv kutayotgan barcha yetkazishlarni yopish"
                    onClick={async () => {
                      const resolved = await action("/deliveries/resolve-all", "POST", undefined,
                        result => result.resolved ? result.resolved + " ta yozuv tekshirildi va yopildi" : "Tekshiruv kutayotgan yozuv yo‘q");
                      if (resolved) setOffset(0);
                    }}>
                    Hammasi tekshirildi
                  </button>
                )}
              </div>
              {deliveryFilter === 'UNKNOWN' && <p className="hint">Tekshirilishi kerak bo‘lgan xabarlar</p>}
              {deliveryFilter === 'FAILED' && <p className="hint">Telegram rad etgan xabarlar</p>}
            </>}
            {tab === "deliveries" && !deliveryFilter && queue.length > 0 && (
              <section className="queue-summary" aria-label="Navbat holati">
                {queue.map(q => (
                  <div key={`${q.chat_id}-${q.state}`}>
                    <b>{q.recipient_label}</b>
                    <Badge value={q.state} />
                    <span>
                      {q.count} ta · {stamp(q.oldest)} dan
                    </span>
                  </div>
                ))}
              </section>
            )}
            {tab === "deliveries" && data.some(row => row.blocked_by && row.blocker_state === 'UNKNOWN') && (
              <p className="hint">Bog‘liq xabar tekshirilgach uning qolgan qismlari yoki yangilanishlari yuboriladi.</p>
            )}
            {tab === "filterchecks" ? (
              <div className="cards">
                <p className="hint">Haydovchi yoki reklama deb ajratilgan xabarlar 24 soat saqlanadi. Baho berilgach matn o‘chiriladi. Mijoz deb belgilash bu xabarni avtomatik yubormaydi.</p>
                {data.map(row => <article className="message-card" key={row.id}>
                  <div className="card-top"><Badge value={row.predicted_category} /><time>{stamp(row.created_at)}</time></div>
                  <h3>{row.source}</h3>
                  <p className="message-text">{row.text}</p>
                  <p className="muted">Filtr sababi: {row.predicted_reason || 'Avtomatik tasnif'}</p>
                  <p className="muted">Saqlash muddati: {stamp(row.expires_at)} gacha</p>
                  <footer className="review-footer"><div className="review-actions">
                    <button disabled={busy} onClick={() => void action('/filterchecks/'+row.id+'/decision','POST',{revision:row.revision,category:row.predicted_category},()=> 'To‘g‘ri deb belgilandi')}>To‘g‘ri</button>
                    <span>Noto‘g‘ri bo‘lsa:</span>
                    {row.predicted_category !== 'CUSTOMER_REQUEST' && <button disabled={busy} className="secondary" onClick={() => void action('/filterchecks/'+row.id+'/decision','POST',{revision:row.revision,category:'CUSTOMER_REQUEST'},()=> 'Mijoz deb belgilandi. Xabar avtomatik yuborilmaydi.')}>Mijoz</button>}
                    {row.predicted_category !== 'DRIVER_OFFER' && <button disabled={busy} className="review-driver" onClick={() => void action('/filterchecks/'+row.id+'/decision','POST',{revision:row.revision,category:'DRIVER_OFFER'},()=> 'Haydovchi deb belgilandi')}>Haydovchi</button>}
                    {row.predicted_category !== 'ADVERTISEMENT' && <button disabled={busy} className="review-advertisement" onClick={() => void action('/filterchecks/'+row.id+'/decision','POST',{revision:row.revision,category:'ADVERTISEMENT'},()=> 'Reklama deb belgilandi')}>Reklama</button>}
                    <button disabled={busy} className="review-other" onClick={() => void action('/filterchecks/'+row.id+'/decision','POST',{revision:row.revision,category:'OTHER'},()=> 'Boshqa deb belgilandi')}>Boshqa</button>
                  </div></footer>
                </article>)}
              </div>
            ) : tab === "reviews" || tab === "requests" ? (
              <div className="cards">
                {data.map((row) => (
                  <article className="message-card" key={row.id}>
                    <div className="card-top">
                      <Badge
                        value={tab === "reviews" ? "UNCERTAIN" : row.status}
                      />
                      <time>{stamp(row.created_at || row.received_at)}</time>
                    </div>
                    <h3>
                      {tab === "reviews"
                        ? row.source
                        : (row.origin_name || "Noma’lum") +
                          (row.direction_known ? " → " : " ↔ ") +
                          (row.destination_name || "Noma’lum")}
                    </h3>
                    {row.labels && (
                      <p className="muted">Belgilar: {row.labels}</p>
                    )}
                    <p className="message-text">
                      {row.text ||
                        "Joriy matn o‘chirilgan; mijoz tarixini oching."}
                    </p>
                    {tab === "reviews" && row.classification_reason && (
                      <p className="muted">Tekshiruv sababi: {row.classification_reason}</p>
                    )}
                    <footer className={tab === "reviews" ? "review-footer" : undefined}>
                      {tab === "reviews" ? (
                        <>
                          <select
                            aria-label="Moderator belgisi"
                            disabled={busy}
                            defaultValue=""
                            onChange={(e) => {
                              if (e.target.value)
                                void action(
                                  "/reviews/" + row.id + "/label",
                                  "POST",
                                  { label: e.target.value },
                                );
                            }}
                          >
                            <option value="" disabled>
                              Belgi qo‘yish
                            </option>
                            {[
                              ["CUSTOMER", "Mijozga o‘xshaydi"],
                              ["DRIVER", "Haydovchi"],
                              ["SPAM", "Spam"],
                              ["OTHER", "Boshqa"],
                              ["CHECK_ROUTE", "Yo‘nalishni tekshirish"],
                            ].map(([v, l]) => (
                              <option key={v} value={v}>
                                {l}
                              </option>
                            ))}
                          </select>
                          {can(actor, "review") && (
                            <div className="review-actions">
                              <button disabled={busy} onClick={() => void decideReview(row, true)}>
                                Mijoz
                              </button>
                              <button className="review-driver" disabled={busy} onClick={() => void decideReview(row, false, null, [], "DRIVER_OFFER")}>
                                Haydovchi
                              </button>
                              <button className="review-advertisement" disabled={busy} onClick={() => void decideReview(row, false, null, [], "ADVERTISEMENT")}>
                                Reklama
                              </button>
                              <button className="review-other" disabled={busy} onClick={() => void decideReview(row, false, null, [], "OTHER")}>
                                Boshqa
                              </button>
                              <button className="review-route" disabled={busy} onClick={() => open("review", row)}>
                                Yo‘nalishni aniqlash
                              </button>
                            </div>
                          )}
                        </>
                      ) : (
                        <>
                          <span className="muted">
                            {row.passengers
                              ? row.passengers + " kishi"
                              : "Son ko‘rsatilmagan"}
                          </span>
                          <button
                            className="secondary"
                            onClick={() => void showRequest(row)}
                          >
                            Batafsil →
                          </button>
                        </>
                      )}
                    </footer>
                  </article>
                ))}
              </div>
            ) : data.length > 0 && (
              <section className="panel table-panel">
                <div className="table-scroll">
                  <table className="responsive-table" data-section={tab} role="table" aria-label={current[1]}>
                    <thead role="rowgroup">
                      <tr role="row">
                        {columns(tab).map((c) => (
                          <th key={c[0]} role="columnheader" scope="col">{c[1]}</th>
                        ))}
                        {tab !== "audit" && <th role="columnheader" scope="col">Amal</th>}
                      </tr>
                    </thead>
                    <tbody role="rowgroup">
                      {data.map((row, i) => (
                        <tr
                          role="row"
                          key={
                            row.id || row.chat_id || row.key || row.user_id || i
                          }
                        >
                          {columns(tab).map(([key, label]) => (
                            <td key={key} data-field={key} role="cell">
                              <span className="table-mobile-label" aria-hidden="true">{label}</span>
                              <div className="table-value">{renderCell(row, key)}</div>
                            </td>
                          ))}
                          {tab !== "audit" && <td className="table-actions-cell" role="cell">
                            <div className="row-actions">
                              {tab === "sources" && (
                                <>
                                  <button
                                    className={
                                      row.enabled ? "secondary" : "small"
                                    }
                                    data-tone={row.enabled ? "caution" : "positive"}
                                    disabled={busy}
                                    onClick={() =>
                                      void action(
                                        "/sources/" +
                                          row.chat_id +
                                          "/monitoring",
                                        "POST",
                                        { enabled: !row.enabled },
                                      )
                                    }
                                  >
                                    {row.enabled ? "To‘xtatish" : "Yoqish"}
                                  </button>
                                  <button
                                    className="secondary"
                                    data-tone="edit"
                                    onClick={() => open("source", row)}
                                  >
                                    Tahrir
                                  </button>
                                  <button
                                    className="secondary"
                                    onClick={async () => {
                                      try {
                                        setDetail({
                                          periods: await api(
                                            "/sources/" +
                                              row.chat_id +
                                              "/periods",
                                          ),
                                        });
                                        setDialog("detail");
                                      } catch (e) {
                                        setError((e as Error).message);
                                      }
                                    }}
                                  >
                                    Davrlar
                                  </button>
                                </>
                              )}
                              {tab === "routes" &&
                                can(actor, "destinations") && (
                                  <button
                                    className="secondary"
                                    data-tone="edit"
                                    onClick={() => open("destination", row)}
                                  >
                                    Guruhni almashtirish
                                  </button>
                                )}
                              {tab === "team" &&
                                (actor.role === "OWNER" ||
                                  row.role !== "SUPERADMIN") && (
                                  <button
                                    className="secondary"
                                    data-tone="edit"
                                    onClick={() => open("team", row)}
                                  >
                                    Tahrir
                                  </button>
                                )}
                              {tab === "settings" &&
                                (row.key === "fallback" ||
                                  can(actor, "super")) && (
                                  <button
                                    className="secondary"
                                    data-tone="edit"
                                    onClick={() => open("setting", row)}
                                  >
                                    O‘zgartirish
                                  </button>
                                )}
                              {tab === "regions" && <>
                                <button className="secondary" data-tone="edit" onClick={() => open("region", row)}>Tahrir</button>
                                {can(actor, "super") && <button className="secondary" data-tone="danger" onClick={() => open("regionDelete", row)}>O‘chirish</button>}
                              </>}
                              {tab === "alerts" && row.active && alertDestination(row.code) && (() => {
                                const [page, title] = alertDestination(row.code)!;
                                const state = row.code === 'unknown_delivery' ? 'UNKNOWN' : row.code === 'delivery_invalid' ? 'FAILED' : '';
                                return <button className="secondary" onClick={() => { chooseTab(page, state); window.scrollTo(0, 0); }}>{title}</button>;
                              })()}
                              {tab === "deliveries" && (
                                <button className="secondary" data-tone="edit" onClick={() => open("delivery", row)}>
                                  To‘liq matn
                                </button>
                              )}
                              {tab === "deliveries" &&
                                can(actor, "super") &&
                                [
                                  "UNKNOWN",
                                  "BLOCKED_PERMISSION",
                                  "FAILED",
                                ].includes(row.state) && (
                                  deliveryActions(row)
                                )}
                              {tab === "deliveries" && can(actor, "super") && row.blocked_by &&
                                ['UNKNOWN','BLOCKED_PERMISSION'].includes(row.blocker_state) && (
                                <button className="secondary" data-tone="caution" onClick={() => open("resolve", {id: row.blocked_by})}>
                                  Oldingi xabarni tekshirish
                                </button>
                              )}
                              {tab === "rules" && <button className="secondary" onClick={() => open("ruleList", row)}>Iboralarni ko‘rish</button>}
                            </div>
                          </td>}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            )}
            {!busy && data.length === 0 && <Empty />}
            <div className="pagination">
              <button
                className="secondary"
                disabled={offset === 0 || busy}
                onClick={() => setOffset(Math.max(0, offset - 100))}
              >
                ← Oldingi
              </button>
              <span>{Math.floor(offset / 100) + 1}-sahifa</span>
              <button
                className="secondary"
                disabled={!more || busy}
                onClick={() => setOffset(offset + 100)}
              >
                Keyingi →
              </button>
            </div>
          </>
        )}
        <div className="footnote">
          Yolchi Bot · {labels[actor.role]} boshqaruvi
        </div>
      </main>
      {dialog && (
        <div
          className="modal-backdrop"
          onClick={() => {
            if (!busy) setDialog(null);
          }}
        >
          <section
            className="modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="modal-title"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="modal-heading">
              <h2 id="modal-title">{dialog === "region" && selected ? "Hududni tahrirlash" : dialogTitle(dialog)}</h2>
              <button
                className="icon-button"
                onClick={() => setDialog(null)}
                aria-label="Yopish"
              >
                ×
              </button>
            </div>
            {error && (
              <p role="alert" className="banner error">
                {error}
              </p>
            )}
            {dialog === "builtInRules" ? (
              <div className="detail">
                <p>Bu yerda faol ichki qoidalar guruhlari va misollar ko‘rsatilgan. Ular siz qo‘shgan iboralardan alohida ishlaydi va bu sahifada tahrirlanmaydi. Misollar to‘liq ro‘yxat emas; qaror xabardagi boshqa belgilar bilan birga chiqariladi.</p>
                {builtInRules.map(([title, description, examples]) => <section key={title}>
                  <h3>{title}</h3><p>{description}</p><p><strong>Misollar:</strong> {examples}</p>
                </section>)}
              </div>
            ) : dialog === "ruleList" ? (
              <div className="detail">
                {ruleFields.map(([key, label]) => <section key={key}>
                  <h3>{label}</h3>
                  <p>{(JSON.parse(selected?.rules || '{}')[key] || []).join(', ') || '—'}</p>
                </section>)}
              </div>
            ) : dialog === "detail" ? (
              <div className="detail">
                {detail?.periods ? (
                  detail.periods.map((p: Row) => (
                    <p key={p.id}>
                      {stamp(p.started_at)} →{" "}
                      {p.stopped_at ? stamp(p.stopped_at) : "Hozir faol"}
                    </p>
                  ))
                ) : (
                  <>
                    {detail?.sources?.map((s: Row) => (
                      <section key={s.id}>
                        <h3>{s.title}</h3>
                        <p className="message-text">{s.text}</p>
                        {s.source_link?.startsWith("https://t.me/") && (
                          <a
                            href={s.source_link}
                            target="_blank"
                            rel="noreferrer"
                          >
                            Manba xabarini ochish ↗
                          </a>
                        )}
                        {s.category === 'CUSTOMER_REQUEST' && s.can_correct && can(actor,'review') && <details className="classification-correction">
                          <summary>Tasnifni tuzatish</summary>
                          <p>Bu xabar mijozniki bo‘lmasa, to‘g‘ri turini belgilang. Qaror filtr statistikasida va o‘rganish xotirasida saqlanadi.</p>
                          <div className="review-actions">
                            {[['DRIVER_OFFER','Haydovchi','review-driver'],['ADVERTISEMENT','Reklama','review-advertisement'],['OTHER','Boshqa','review-other']].map(([category,label,style])=>
                              <button type="button" className={style} key={category} disabled={busy} onClick={()=>void action('/messages/'+s.id+'/classification','POST',{revision:s.revision,category},()=> 'Tasnif tuzatildi va filtrga saqlandi')}>{label}</button>)}
                          </div>
                        </details>}
                        <small>
                          {stamp(s.sent_at)}
                          {s.deleted ? " · Manba o‘chirilgan" : ""}
                        </small>
                        {s.revisions?.map((v: Row) => (
                          <details key={v.revision}>
                            <summary>
                              {v.revision}-tahrir · {stamp(v.created_at)}
                            </summary>
                            <p className="message-text">{v.text}</p>
                          </details>
                        ))}
                      </section>
                    ))}
                    <h3>Yetkazilishlar</h3>
                    {detail?.deliveries?.map((d: Row) => (
                      <p key={d.id}>
                        {d.recipient_label} · {d.part + 1}-qism{" "}
                        <Badge value={d.state} />
                      </p>
                    ))}
                  </>
                )}
              </div>
            ) : (
              <form onSubmit={(e) => void submit(e)}>
                {dialog === "source" && (
                  <>
                    {selected ? <div className="field">
                      <b>Manba guruhi</b>
                      <p>{selected.title}</p>
                      <input type="hidden" name="chatId" value={selected.chat_id} />
                    </div> : groupField("chatId")}
                    <Field label="Guruhning kontekst yo‘nalishi">
                      {routeSelect()}
                    </Field>
                    <p className="hint">
                      Userbot avval guruhga a’zo bo‘lishi kerak. Saqlagach
                      monitoringni alohida yoqing.
                    </p>
                  </>
                )}
                {dialog === "route" && (
                  <>
                    <Field label="Birinchi hudud">{regionSelect("a")}</Field>
                    <Field label="Ikkinchi hudud">{regionSelect("b")}</Field>
                    {groupField("destination")}
                    <p className="hint">
                      Bitta guruh ikki tomonga xizmat qiladi. Botning yozish
                      huquqi saqlashdan oldin tekshiriladi.
                    </p>
                  </>
                )}
                {dialog === "destination" && (
                  <>
                    <p>
                      {selected?.origin} ↔ {selected?.destination_name}
                    </p>
                    {groupField("chatId", { id: String(selected?.destination || ''), title: selected?.title || 'Joriy guruh' })}
                    <p className="hint">
                      Hali yuborilmagan xabarlar yangi guruhga o‘tadi.
                      Yetkazilganlari takrorlanmaydi.
                    </p>
                  </>
                )}
                {dialog === "region" && (
                  <>
                    <Field label="Hudud nomi">
                      <input name="name" required maxLength={100} defaultValue={selected?.name || ""} />
                    </Field>
                    <div className="field">
                      <label htmlFor={regionParentId}>Tegishli viloyat</label>
                      <div className="region-parent">
                        <select id={regionParentId} name="parentId" value={regionParent} onChange={e => setRegionParent(e.target.value)}>
                          <option value="">Tanlanmagan</option>
                          {selected?.parent_id && !regions.some(r => r.id === selected.parent_id) &&
                            <option value={selected.parent_id}>{selected.parent_name}</option>}
                          {regions.filter(r => r.id !== selected?.id && (!r.parent_id || String(r.id) === regionParent))
                            .map(r => <option key={r.id} value={r.id}>{r.name}</option>)}
                        </select>
                        <button type="button" className="secondary" aria-label="Viloyat qo‘shish" title="Viloyat qo‘shish"
                          aria-expanded={provinceOpen} onClick={() => setProvinceOpen(!provinceOpen)}>+</button>
                      </div>
                    </div>
                    {provinceOpen && <fieldset className="trip-fields">
                      <legend>Yangi viloyat</legend>
                      <Field label="Viloyat nomi"><input maxLength={100} value={provinceName}
                        onChange={e => setProvinceName(e.target.value)} /></Field>
                      <Field label="Viloyat nomining yozilish variantlari"><input maxLength={1000} value={provinceAliases}
                        onChange={e => setProvinceAliases(e.target.value)} /></Field>
                      <button type="button" className="secondary" disabled={provinceBusy}
                        onClick={() => void saveProvince()}>{provinceBusy ? 'Saqlanmoqda…' : 'Viloyatni saqlash'}</button>
                    </fieldset>}
                    <Field label="Yozilish variantlari (vergul bilan)">
                      <input
                        name="aliases"
                        maxLength={1000}
                        placeholder="urgut,ургут"
                        defaultValue={selected?.aliases || ""}
                      />
                    </Field>
                  </>
                )}
                {dialog === "regionDelete" && <p>«{selected?.name}» hududini o‘chirmoqchimisiz?</p>}
                {dialog === "team" && (
                  <>
                    {selected ? <div className="field">
                      <b>Jamoa a’zosi</b>
                      <p>{personName(selected)}</p>
                      <input type="hidden" name="userId" value={selected.user_id} />
                    </div> : <>
                      <Field label="Jamoa a’zosini tanlang">
                        <select name="userId" required defaultValue="">
                          <option value="">Odamni tanlang</option>
                          {pickerItems.map(p => <option key={p.id} value={p.id}>
                            {personName({display_name: p.title, username: p.username})}
                          </option>)}
                        </select>
                      </Field>
                      {telegramPicker('person')}
                      {refreshPicker()}
                    </>}
                    <Field label="Rol">
                      <select
                        name="role"
                        defaultValue={selected?.role || "ADMIN"}
                      >
                        {[
                          "ADMIN",
                          "MODERATOR",
                          ...(actor.role === "OWNER" ? ["SUPERADMIN"] : []),
                        ].map((role) => (
                          <option key={role} value={role}>
                            {labels[role]}
                          </option>
                        ))}
                      </select>
                    </Field>
                    <label className="check">
                      <input
                        type="checkbox"
                        name="active"
                        defaultChecked={selected ? selected.active : true}
                      />
                      Faol kirish
                    </label>
                    <label className="check">
                      <input
                        type="checkbox"
                        name="manageDestinations"
                        defaultChecked={selected?.manage_destinations}
                      />
                      Adminga yo‘nalishlarni boshqarishga ruxsat
                    </label>
                  </>
                )}
                {dialog === "setting" && (
                  <>
                    {selected?.key === 'fallback' ? groupField('value', { id: String(selected.value || ''), title: selected.title || 'Joriy zaxira guruhi' }) :
                    <Field label={settingLabel(selected?.key)}><input name="value" required defaultValue={selected?.value} /></Field>}
                    {selected?.key === "fallback" && (
                      <p className="hint">
                        Mos yo‘nalishi bo‘lmagan yangi so‘rovlar shu guruhga
                        boradi.
                      </p>
                    )}
                  </>
                )}
                {dialog === "review" && (
                  <>
                    <p className="message-text preview">{selected?.text}</p>
                    <Field label="Kerak bo‘lsa yo‘nalish konteksti">
                      {routeSelect()}
                    </Field>
                    {Array.from({ length: manualParts }, (_, i) => (
                      <section className="trip-fields" key={i}>
                        <h3>{i + 1}-safar</h3>
                        <Field label="Qayerdan">
                          {regionSelect("origin" + i, true)}
                        </Field>
                        <Field label="Qayerga">
                          {regionSelect("destination" + i, true)}
                        </Field>
                        <Field label="Yo‘lovchilar soni">
                          <input
                            name={"passengers" + i}
                            type="number"
                            min="1"
                            max="100"
                          />
                        </Field>
                        <Field label="Safar vaqti">
                          <input
                            name={"time" + i}
                            maxLength={100}
                            placeholder="Faqat xabarda yozilgan bo‘lsa"
                          />
                        </Field>
                      </section>
                    ))}
                    <button
                      type="button"
                      className="secondary"
                      disabled={manualParts >= 10}
                      onClick={() => setManualParts(manualParts + 1)}
                    >
                      {manualParts
                        ? "+ Yana safar"
                        : "Safarni qo‘lda aniqlashtirish"}
                    </button>
                    {manualParts > 0 && (
                      <button
                        type="button"
                        className="secondary"
                        onClick={() => setManualParts(0)}
                      >
                        Avtomatik aniqlash
                      </button>
                    )}
                    <p className="hint">
                      Qaror faqat hozir ko‘rsatilgan tahrirga qo‘llanadi.
                    </p>
                  </>
                )}
                {(dialog === "resolve" || dialog === "delivery") && (
                  <>
                    {previewError && <p className="hint" role="alert">{previewError}</p>}
                    {!deliveryPreview && !previewError && <p role="status">Xabar olinmoqda…</p>}
                    {deliveryPreview && <div className="detail">
                      <Badge value={deliveryPreview.error === "OPERATOR_REVIEWED" ? "REVIEWED" : deliveryPreview.state} />
                      <p><b>{deliveryPreview.recipient_label}</b> · {deliveryKinds[deliveryPreview.kind] || 'Xabar'} · {stamp(deliveryPreview.created_at)}</p>
                      {deliveryPreview.parts > 1 && <p>Uzun xabarning {deliveryPreview.part + 1}/{deliveryPreview.parts} qismi</p>}
                      {deliveryPreview.sources?.map((source: Row) => <section key={source.id}>
                        <h3>Asl xabar · {source.title}</h3>
                        <p className="message-text">{source.text || 'Asl xabar matni saqlanmagan.'}</p>
                        {source.source_link?.startsWith('https://t.me/') && <a href={source.source_link} target="_blank" rel="noreferrer">Manba xabarini ochish ↗</a>}
                      </section>)}
                      <h3>Yuborish matni</h3>
                      <p className="message-text">{deliveryPreview.text || 'Xabar matni mavjud emas.'}</p>
                    </div>}
                    {dialog === "resolve" && <>
                    <p className="hint">
                      Shu matnni Telegram chatidan qidiring. Topilsa yuborilgan deb belgilang.
                      Yo‘qligiga ishonch hosil qilsangiz, qayta yuborishni tanlang.
                    </p>
                    {deliveryPreview && can(actor, "super") &&
                      ["UNKNOWN", "BLOCKED_PERMISSION", "FAILED"].includes(deliveryPreview.state) &&
                      deliveryActions(deliveryPreview)}
                    </>}
                  </>
                )}
                {dialog === "rule" && (
                  <>
                    <p className="hint">Faqat kerakli toifani to‘ldiring. Har qatorga bitta yangi ibora yozing. Saqlangach u mavjud ro‘yxatga qo‘shiladi.</p>
                    {ruleFields.map(([key, label, example]) => <div key={key}>
                      <Field label={label}><textarea name={key} rows={2} placeholder={example} value={ruleInput[key] || ''}
                        onChange={e => setRuleInput(previous => ({...previous, [key]: e.target.value}))} /></Field>
                      {ruleChecks.filter(item => item.category === key).map((item, index) => {
                        const names = (item.otherCategories || []).map((other: string) => ruleFields.find(([k]) => k === other)?.[1] || other).join(', ');
                        const internal = ({CUSTOMER_REQUEST:'mijoz',DRIVER_OFFER:'haydovchi',ADVERTISEMENT:'reklama',SPAM:'spam',OTHER:'boshqa'} as Record<string,string>)[item.internalCategory];
                        return <p className="hint" key={index}>{item.phrase}: {item.status === 'EXISTS' ? 'Bu toifada bor' : item.status === 'OTHER_CATEGORY' ? `Boshqa toifada bor: ${names}` : 'Yangi ibora'}{internal ? ` · Ichki filtr yakka iborani ${internal} deb aniqladi` : ''}</p>;
                      })}
                    </div>)}
                    <p className="hint" role="status">{ruleCheckBusy ? 'Iboralar tekshirilmoqda…' : ruleCheckError ? `Tekshirib bo‘lmadi: ${ruleCheckError}` : 'Ichki filtr xabarni boshqa so‘zlar bilan birga boshqacha baholashi mumkin.'}</p>
                  </>
                )}
                <div className="modal-actions">
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => setDialog(null)}
                  >
                    {dialog === "delivery" || dialog === "resolve" ? "Yopish" : "Bekor qilish"}
                  </button>
                  {dialog !== "delivery" && dialog !== "resolve" &&
                  <button type="submit" disabled={busy || (dialog === "region" && provinceOpen) || (dialog === "rule" && (ruleCheckBusy || ruleChecks.some(item => item.status === "OTHER_CATEGORY")))}>
                    {busy
                      ? "Bajarilmoqda…"
                      : dialog === "regionDelete" ? "Hududni o‘chirish"
                      : dialog === "review" ? "Mijoz sifatida yuborish" : "Tasdiqlash"}
                  </button>}
                </div>
              </form>
            )}
          </section>
        </div>
      )}
    </div>
  );
}
async function allRows(path: string) {
  const rows: Row[] = [];
  for (let offset = 0; offset < 100000; offset += 100) {
    const page = await api<Page>(path + "?offset=" + offset);
    rows.push(...page.items);
    if (!page.hasMore) break;
  }
  return rows;
}
function settingLabel(key: string) {
  return (
    (
      {
        fallback: "Zaxira guruhi",
        per_group_per_minute: "Bir guruhga daqiqalik limit",
        global_per_second: "Botning umumiy sekundlik limiti",
      } as Record<string, string>
    )[key] || key
  );
}
function columns(tab: string): string[][] {
  return (
    (
      {
        sources: [
          ["title", "Guruh"],
          ["route_title", "Kontekst"],
          ["enabled", "Monitoring"],
          ["access", "Kirish"],
          ["access_error_detail", "Tekshiruv sababi"],
          ["last_seen", "Oxirgi xabar"],
        ],
        routes: [
          ["origin", "Hudud"],
          ["destination_name", "Hudud"],
          ["title", "Haydovchilar guruhi"],
          ["access", "Huquq"],
        ],
        regions: [
          ["name", "Hudud"],
          ["parent_name", "Viloyat"],
          ["aliases", "Variantlar"],
        ],
        deliveries: [
          ["recipient_label", "Qabul qiluvchi"],
          ["kind", "Turi"],
          ["state", "Holat"],
          ["text", "Xabar"],
          ["created_at", "Qabul vaqti"],
          ["error", "Sabab"],
        ],
        accounts: [
          ["name", "Akkaunt"],
          ["state", "Ulanish"],
          ["last_seen", "Oxirgi aloqa"],
          ["detail", "Izoh"],
        ],
        team: [
          ["display_name", "Jamoa a’zosi"],
          ["role", "Rol"],
          ["active", "Faol"],
          ["manage_destinations", "Yo‘nalish huquqi"],
        ],
        settings: [
          ["key", "Sozlama"],
          ["value", "Qiymat"],
        ],
        rules: [
          ["name", "Versiya"],
          ["active", "Faol"],
          ["created_at", "Sana"],
        ],
        alerts: [
          ["summary", "Muammo"],
          ["active", "Faol"],
          ["occurrences", "Takror"],
          ["undelivered", "Yetmagan bildirishnomalar"],
          ["updated_at", "Vaqt"],
        ],
        audit: [
          ["actor_label", "Kim bajardi"],
          ["action", "Nima qilindi"],
          ["target_label", "Nimaga tegishli"],
          ["created_at", "Vaqt"],
        ],
      } as Record<string, string[][]>
    )[tab] || []
  );
}
function renderCell(row: Row, key: string) {
  const v = row[key];
  if (key === "key") return settingLabel(v);
  if (key === "value" && row.key === "fallback") return row.title || (v ? "Sozlangan" : "Tanlanmagan");
  if (key === "display_name") return personName(row);
  if (key === "kind") return deliveryKinds[v] || "Boshqa xabar";
  if (key === "text") return <p className="delivery-text-preview">{v || 'Xabar matni mavjud emas.'}</p>;
  if (key === "action") return auditActions[v] || "Boshqaruv amali";
  if (key === "access_error_detail") return v
    ? <span>{row.access === "OK" ? "Oxirgi xato" : "Sabab"} · {stamp(row.access_error_at)}<br />{v}</span>
    : "—";
  if (key === "error") return deliveryReason(row);
  if (key === "state" && row.state === "CANCELLED" && row.error === "OPERATOR_REVIEWED")
    return <Badge value="REVIEWED" />;
  if (typeof v === "boolean")
    return (
      <span className={"dot-label " + (v ? "yes" : "")}>
        {v ? "Ha" : "Yo‘q"}
      </span>
    );
  if (["state", "role", "access"].includes(key))
    return <Badge value={String(v || "—")} />;
  if (key.endsWith("_at") || key === "last_seen") return stamp(v);
  return v == null ? "—" : String(v);
}
function personName(person: Row) {
  const username = person.username ? `@${person.username}` : '';
  return person.display_name && username && person.display_name !== username
    ? `${person.display_name} · ${username}`
    : person.display_name || username || 'Jamoa a’zosi';
}
function dialogTitle(dialog: string) {
  return (
    (
      {
        source: "Manba guruh",
        route: "Yo‘nalish qo‘shish",
        destination: "Guruhni almashtirish",
        region: "Hudud qo‘shish",
        team: "Jamoa a’zosi",
        setting: "Sozlamani o‘zgartirish",
        review: "Yo‘nalishni aniqlash",
        resolve: "Yetkazishni tekshirish",
        delivery: "Navbatdagi xabar matni",
        regionDelete: "Hududni o‘chirish",
        rule: "Filtrga ibora qo‘shish",
        ruleList: "Filtr iboralari",
        builtInRules: "Ichki filtr qoidalari",
        detail: "Batafsil ma’lumot",
      } as Record<string, string>
    )[dialog] || dialog
  );
}
createRoot(document.getElementById("root")!).render(<App />);
