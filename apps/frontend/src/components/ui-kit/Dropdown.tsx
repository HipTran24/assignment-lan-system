import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react';
import { Check, ChevronDown } from 'lucide-react';
import './dropdown.css';

type Props = {
  label: string;
  value: string;
  options: Record<string, string>;
  onChange: (value: string) => void;
};

export default function Dropdown({ label, value, options, onChange }: Props) {
  const id = useId();
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const [placement, setPlacement] = useState<{
    above: boolean;
    height: number;
    left: number;
    width: number;
  } | null>(null);
  const [active, setActive] = useState(-1);
  const entries = Object.entries(options).sort(
    ([a], [b]) => Number(b === '') - Number(a === ''),
  );
  const selected = entries.findIndex(([key]) => key === value);
  const open = !!placement;
  function show() {
    const rect = trigger.current!.getBoundingClientRect();
    const below = innerHeight - rect.bottom - 16;
    const above = rect.top - 16;
    const up = below < Math.min(330, entries.length * 40 + 10) && above > below;
    const width = Math.min(
      innerWidth - 24,
      Math.max(rect.width, ...entries.map(([, text]) => text.length * 8 + 70)),
    );
    const left =
      rect.left + width <= innerWidth - 12
        ? 0
        : Math.max(12 - rect.left, rect.width - width);
    setPlacement({
      above: up,
      height: Math.max(40, up ? above : below),
      left,
      width,
    });
    setActive(-1);
  }
  function choose(index: number) {
    if (entries[index]) onChange(entries[index][0]);
    setPlacement(null);
    trigger.current?.focus({ preventScroll: true });
  }
  useEffect(() => {
    if (!open) return;
    const outside = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setPlacement(null);
    };
    const close = () => setPlacement(null);
    document.addEventListener('pointerdown', outside);
    window.addEventListener('resize', close);
    return () => {
      document.removeEventListener('pointerdown', outside);
      window.removeEventListener('resize', close);
    };
  }, [open]);
  useEffect(() => {
    if (open && active >= 0)
      document
        .getElementById(id + '-' + active)
        ?.scrollIntoView({ block: 'nearest' });
  }, [active, open, id]);
  function keydown(e: KeyboardEvent<HTMLButtonElement>) {
    if (!open) {
      if (['ArrowUp', 'ArrowDown'].includes(e.key)) {
        e.preventDefault();
        show();
      }
      return;
    }
    switch (e.key) {
      case 'Escape':
        e.stopPropagation();
        setPlacement(null);
        break;
      case 'ArrowDown':
        setActive(((active < 0 ? selected : active) + 1) % entries.length);
        break;
      case 'ArrowUp':
        setActive(
          ((active < 0 ? selected : active) + entries.length - 1) %
            entries.length,
        );
        break;
      case 'Home':
        setActive(0);
        break;
      case 'End':
        setActive(entries.length - 1);
        break;
      case 'Enter':
      case ' ':
        choose(active < 0 ? selected : active);
        break;
      default:
        return;
    }
    e.preventDefault();
  }
  return (
    <div className="choice" ref={root}>
      <button
        ref={trigger}
        type="button"
        className="choice-trigger"
        role="combobox"
        aria-label={label}
        aria-controls={open ? id : undefined}
        aria-expanded={open}
        aria-activedescendant={
          open && active >= 0 ? id + '-' + active : undefined
        }
        onBlur={() => setPlacement(null)}
        onKeyDown={keydown}
        onClick={() => (open ? setPlacement(null) : show())}
      >
        <span>{options[value] ?? label}</span>
        <ChevronDown size={16} aria-hidden />
      </button>
      {placement && (
        <div
          role="listbox"
          aria-label={label}
          id={id}
          className="choice-list"
          style={{
            [placement.above ? 'bottom' : 'top']: 'calc(100% + 6px)',
            maxHeight: placement.height,
            left: placement.left,
            width: placement.width,
          }}
          onMouseDown={(e) => e.preventDefault()}
        >
          {entries.map(([key, text], i) => (
            <div
              key={key}
              id={id + '-' + i}
              role="option"
              aria-selected={value === key}
              data-active={active === i}
              onPointerMove={() => setActive(-1)}
              onClick={() => choose(i)}
            >
              <span>{text}</span>
              {value === key && (
                <Check size={17} strokeWidth={2.4} aria-hidden />
              )}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
