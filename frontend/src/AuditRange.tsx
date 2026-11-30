import { useEffect, useId, useRef, useState } from 'react';
import type { KeyboardEvent } from 'react';

type Bound = 'from' | 'to';
const shortcuts = [
  ['today', 'Bugun'], ['yesterday', 'Kecha'], ['week', 'Bir hafta'], ['month', 'Bir oy'],
] as const;
type Shortcut = typeof shortcuts[number][0];
type Range = { from: string; to: string; shortcut?: Shortcut };
export const emptyAuditFilter: Range = { from: '', to: '' };

const months = ['Yanvar', 'Fevral', 'Mart', 'Aprel', 'May', 'Iyun', 'Iyul', 'Avgust', 'Sentabr', 'Oktabr', 'Noyabr', 'Dekabr'];
const weekdays = ['Dushanba', 'Seshanba', 'Chorshanba', 'Payshanba', 'Juma', 'Shanba', 'Yakshanba'];
const days = (n: number) => Array.from({ length: n }, (_, i) => i);
const pad = (n: number) => String(n).padStart(2, '0');
const localCalendar = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Tashkent', year: 'numeric', month: '2-digit', day: '2-digit',
});

function today() {
  const parts = Object.fromEntries(localCalendar.formatToParts(new Date()).map(({ type, value }) => [type, value]));
  return `${parts.year}-${parts.month}-${parts.day}`;
}

// Use UTC for calendar arithmetic independently of the viewer's timezone.
function calendarDate(year: number, month: number, day: number) {
  const date = new Date(0);
  date.setUTCFullYear(year, month, day);
  return date;
}
function dateKey(date: Date) {
  return `${String(date.getUTCFullYear()).padStart(4, '0')}-${pad(date.getUTCMonth() + 1)}-${pad(date.getUTCDate())}`;
}
function shiftDay(value: string, step: number) {
  const [year, month, day] = value.split('-').map(Number);
  return dateKey(calendarDate(year, month - 1, day + step));
}
function monthBefore(value: string) {
  const [year, month, day] = value.split('-').map(Number);
  return dateKey(calendarDate(year, month - 2, Math.min(day, calendarDate(year, month - 1, 0).getUTCDate())));
}
export function auditQuery(range: Range) {
  // The API uses an exclusive upper bound. A manually selected end day is inclusive.
  return range.from && range.to ? {
    from: `${range.from}T00:00`,
    to: range.shortcut ? 'now' : `${shiftDay(range.to, 1)}T00:00`,
  } : null;
}

function CalendarIcon() {
  return <svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round">
    <rect x="4" y="5" width="16" height="15" rx="2" />
    <path d="M8 3v4m8-4v4M4 10h16m-12 4h.1m3.9 0h.1m3.9 0h.1M8 17h.1m3.9 0h.1" />
  </svg>;
}

function DatePicker({ label, selected, seed, latest, onPick, onClose }: {
  label: string; selected: string; seed: string; latest: string; onPick: (value: string) => void; onClose: () => void;
}) {
  const [cursor, setCursor] = useState(seed);
  const month = cursor.slice(0, 7);
  const [year, monthNumber] = month.split('-').map(Number);
  const calendar = useRef<HTMLDivElement>(null);
  const focusDay = useRef(true);
  useEffect(() => {
    if (focusDay.current) calendar.current?.querySelector<HTMLButtonElement>('button[tabindex="0"]')?.focus({ preventScroll: true });
    focusDay.current = false;
  }, [cursor]);
  const first = (calendarDate(year, monthNumber - 1, 1).getUTCDay() + 6) % 7;
  const count = calendarDate(year, monthNumber, 0).getUTCDate();
  function moveDay(event: KeyboardEvent<HTMLButtonElement>, day: number) {
    const step = ({ ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 } as Record<string, number>)[event.key];
    if (step === undefined) return;
    event.preventDefault();
    const next = calendarDate(year, monthNumber - 1, day + step);
    const value = dateKey(next);
    if (next.getUTCFullYear() < 1 || value > latest) return;
    focusDay.current = true;
    setCursor(value);
  }
  return <div className="audit-picker" role="dialog" aria-label={label} onKeyDown={event => {
    if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); onClose(); }
  }}>
    <div className="audit-month">
      <div className="audit-month-name">
        <select aria-label="Oy" value={monthNumber} onChange={e => setCursor(dateKey(calendarDate(year, Number(e.target.value) - 1, 1)))}>
          {months.map((name, i) => <option key={name} value={i + 1} disabled={dateKey(calendarDate(year, i, 1)) > latest}>{name}</option>)}
        </select>
        <span>{year}</span>
      </div>
      <button type="button" aria-label="Oldingi oy" disabled={month === '0001-01'}
        onClick={() => setCursor(dateKey(calendarDate(year, monthNumber - 2, 1)))}>‹</button>
      <button type="button" aria-label="Keyingi oy" disabled={month === latest.slice(0, 7)}
        onClick={() => setCursor(dateKey(calendarDate(year, monthNumber, 1)))}>›</button>
    </div>
    <div className="audit-days" ref={calendar}>
      {weekdays.map(name => <span title={name} key={name}>{name[0]}</span>)}
      {days(first).map(i => <span aria-hidden="true" key={`gap-${i}`} />)}
      {days(count).map(i => {
        const value = `${month}-${pad(i + 1)}`;
        return <button key={value} type="button" aria-label={`${i + 1} ${months[monthNumber - 1]} ${year}`}
          aria-pressed={selected === value} aria-current={latest === value ? 'date' : undefined}
          disabled={value > latest} tabIndex={cursor === value ? 0 : -1}
          onKeyDown={event => moveDay(event, i + 1)} onClick={() => onPick(value)}>{i + 1}</button>;
      })}
    </div>
  </div>;
}

export function AuditRange({ value, onChange }: { value: Range; onChange: (range: Range) => void }) {
  const [opened, setOpened] = useState<Bound | null>(null);
  const fields = useRef<HTMLDivElement>(null);
  const triggers = useRef<Partial<Record<Bound, HTMLButtonElement>>>({});
  const id = useId();
  const latest = today();
  useEffect(() => {
    if (!opened) return;
    const closeOutside = (event: PointerEvent) => {
      if (!fields.current?.contains(event.target as Node)) setOpened(null);
    };
    document.addEventListener('pointerdown', closeOutside);
    return () => document.removeEventListener('pointerdown', closeOutside);
  }, [opened]);

  function close(bound: Bound) {
    setOpened(null);
    triggers.current[bound]?.focus({ preventScroll: true });
  }
  function pick(bound: Bound, date: string) {
    const from = bound === 'from' ? date : value.from;
    const to = bound === 'to' ? date : value.to;
    onChange(from && to && from > to ? { from: to, to: from } : { from, to });
    close(bound);
  }
  function applyShortcut(shortcut: Shortcut) {
    setOpened(null);
    const to = today();
    const from = shortcut === 'today' ? to : shortcut === 'yesterday' ? shiftDay(to, -1)
      : shortcut === 'week' ? shiftDay(to, -7) : monthBefore(to);
    onChange({ from, to, shortcut });
  }
  const bounds: [Bound, string][] = [['from', 'Boshlanish'], ['to', 'Tugash']];
  return <div className="audit-filter" role="group" aria-label="Amallar tarixi filtri">
    <div className="audit-fields" ref={fields} onBlur={event => {
      if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setOpened(null);
    }}>
      {bounds.map(([bound, label]) => <div key={bound} className={`audit-date-field audit-${bound}`}>
        <span className="audit-date-label" id={`${id}-${bound}-label`}>{label}</span>
        <button type="button" className="audit-date-trigger" ref={el => { if (el) triggers.current[bound] = el; }}
          aria-labelledby={`${id}-${bound}-label ${id}-${bound}-value`} aria-haspopup="dialog" aria-expanded={opened === bound}
          onClick={() => setOpened(opened === bound ? null : bound)}>
          <span id={`${id}-${bound}-value`} className={value[bound] ? '' : 'audit-placeholder'}>
            {value[bound] ? value[bound].split('-').reverse().join('.') : 'Sana tanlang'}
          </span>
          <CalendarIcon />
        </button>
        {opened === bound && <DatePicker label={label} latest={latest} selected={value[bound]}
          seed={value[bound] || value[bound === 'to' ? 'from' : 'to'] || latest}
          onClose={() => close(bound)} onPick={date => pick(bound, date)} />}
      </div>)}
    </div>
    <div className="audit-actions">
      {shortcuts.map(([shortcut, label]) => <button key={shortcut} type="button" className="secondary"
        aria-pressed={value.shortcut === shortcut} onClick={() => applyShortcut(shortcut)}>{label}</button>)}
      <button type="button" className="secondary audit-clear" disabled={!value.from && !value.to}
        onClick={() => { setOpened(null); onChange(emptyAuditFilter); }}>Tozalash</button>
    </div>
  </div>;
}
