// <!-- Lucian UX/UI Prompt #047 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#047 -->
import { useState, useRef, useEffect } from "react";
import { type RecordData as Row } from "./api";
import "./reports.css";

const number = (v: number) => Number(v).toLocaleString("vi-VN");
const money = (v: number) => number(v) + " ₫";
const labels: Record<string, string> = {
  WALLET: "Ví Smart",
  VIETQR: "VietQR",
  MOMO_QR: "MoMo",
  VNPAY_QR: "VNPay",
  CASH: "Tiền mặt",
};
const colors = ["#08766b", "#e8a04b", "#6895ce", "#a478ae", "#d26f62"];
const periods = [7, 30, 90];
export function Period({
  days,
  set,
}: {
  days: number;
  set: (n: number) => void;
}) {
  const [direction, move] = useState("");
  const index = periods.indexOf(days);
  function choose(n: number) {
    move(n > index ? "go-r" : "go-l");
    set(periods[n]);
  }
  return (
    <div
      className={"ux u047-seg " + direction}
      role="radiogroup"
      aria-label="Kỳ thống kê"
    >
      <span
        className="u047-knob"
        aria-hidden="true"
        style={{
          left: `calc(4px + (100% - 8px) * ${index / 3})`,
          right: `calc(4px + (100% - 8px) * ${(2 - index) / 3})`,
        }}
      />
      {periods.map((n, i) => (
        <button
          key={n}
          className="u047-opt"
          role="radio"
          aria-checked={n === days}
          tabIndex={n === days ? 0 : -1}
          onClick={() => choose(i)}
          onKeyDown={(e) => {
            const d = ["ArrowDown", "ArrowRight"].includes(e.key)
              ? 1
              : ["ArrowUp", "ArrowLeft"].includes(e.key)
                ? -1
                : 0;
            if (d) {
              e.preventDefault();
              const next = (i + 3 + d) % 3;
              choose(next);
              e.currentTarget
                .parentElement!.querySelectorAll("button")
                [next].focus();
            }
          }}
        >
          {n} ngày
        </button>
      ))}
    </div>
  );
}

function Trend({
  daily,
  field,
  title,
}: {
  daily: Row[];
  field: string;
  title: string;
}) {
  const values = daily.map((d) => d[field] as number),
    min = Math.min(0, ...values),
    max = Math.max(1, ...values),
    total = values.reduce((a, b) => a + b, 0);
  const [shown, set] = useState({ total: 0, values: values.map(() => 0) });
  const current = useRef(shown),
    [hover, mark] = useState<number | null>(null);
  useEffect(() => {
    const start = performance.now(),
      from = current.current;
    let frame = 0;
    function tick(now: number) {
      const t = matchMedia("(prefers-reduced-motion: reduce)").matches
        ? 1
        : 1 - Math.pow(1 - Math.min(1, Math.max(0, now - start) / 750), 4);
      current.current = {
        total: Math.round(from.total + (total - from.total) * t),
        values: values.map((v, i) => {
          const old =
            from.values[
              Math.round((i * (from.values.length - 1)) / (values.length - 1))
            ];
          return old + (v - old) * t;
        }),
      };
      set(current.current);
      if (t < 1) frame = requestAnimationFrame(tick);
    }
    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [daily]);
  const fmt = field === "revenue" ? money : number;
  const pts = values.map((_, i) => [
    (i * 500) / (values.length - 1),
    148 - (136 * ((shown.values[i] ?? 0) - min)) / (max - min),
  ]);
  const curve = pts
    .map(([x, y], i) => (i ? "L" + x + "," + y : "M" + x + "," + y))
    .join(" ");
  const active = hover !== null && daily[hover] ? hover : daily.length - 1;
  const x = pts[active][0],
    y = pts[active][1];
  const date = (i: number) =>
    daily[i].day.slice(5).split("-").reverse().join("/");
  return (
    <section className={"trend " + field}>
      <p>{title}</p>
      <strong>{fmt(shown.total)}</strong>
      <div className="trendLegend">
        {date(active)} · {fmt(values[active])}
      </div>
      <svg
        viewBox="0 0 500 160"
        role="img"
        aria-label={title + " theo ngày"}
        onPointerMove={(e) => {
          const rect = e.currentTarget.getBoundingClientRect();
          mark(
            Math.round(
              ((e.clientX - rect.left) / rect.width) * (values.length - 1),
            ),
          );
        }}
        onPointerLeave={() => mark(null)}
      >
        <defs>
          <linearGradient id={field} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stopColor="currentColor" stopOpacity=".28" />
            <stop offset="1" stopColor="currentColor" stopOpacity="0" />
          </linearGradient>
        </defs>
        {[12, 80, 148].map((y) => (
          <path
            key={y}
            d={"M0 " + y + "h500"}
            stroke="#d4e3df"
            strokeDasharray="3 5"
          />
        ))}
        <path d={curve + "L500,160L0,160Z"} fill={"url(#" + field + ")"} />
        <path
          d={curve}
          fill="none"
          stroke="currentColor"
          strokeWidth="2.6"
          strokeLinejoin="round"
        />
        <circle cx={x} cy={y} r="9" fill="currentColor" opacity=".18" />
        <circle
          cx={x}
          cy={y}
          r="5.5"
          fill="white"
          stroke="currentColor"
          strokeWidth="3"
        />
      </svg>
      <div className="trendDates">
        {[0, 0.25, 0.5, 0.75, 1].map((v) => (
          <span key={v}>{date(Math.round(v * (daily.length - 1)))}</span>
        ))}
      </div>
    </section>
  );
}

function Split({
  rows,
  title,
  currency = false,
}: {
  rows: Row[];
  title: string;
  currency?: boolean;
}) {
  const total = rows.reduce((s, r) => s + Number(r.value), 0);
  return (
    <section>
      <h2>{title}</h2>
      {!total ? (
        <p>Chưa có dữ liệu trong kỳ</p>
      ) : (
        <>
          <div className="splitBar">
            {rows.map((r, i) => (
              <span
                key={r.name}
                style={{
                  width: (100 * r.value) / total + "%",
                  background: colors[i % 5],
                }}
              />
            ))}
          </div>
          {rows.map((r, i) => (
            <div key={r.name} className="statLine">
              <i style={{ background: colors[i % 5] }} />
              <span>{labels[r.name] || r.name}</span>
              <b>{currency ? money(r.value) : number(r.value)}</b>
              <em>{((r.value * 100) / total).toFixed(1)}%</em>
            </div>
          ))}
        </>
      )}
    </section>
  );
}

const crowdMeta: Record<
  string,
  { label: string; color: string; rank: number }
> = {
  HIGH: { label: "Đang đông", color: "#d26f62", rank: 3 },
  MEDIUM: { label: "Vừa phải", color: "#e8a04b", rank: 2 },
  LOW: { label: "Đang vắng", color: "#08766b", rank: 1 },
};

export function Reports({
  report,
  stats,
  rides,
}: {
  report: Row;
  stats: Row;
  rides: Row[];
}) {
  if (!report?.daily) return <p>Đang tải thống kê…</p>;
  const { daily, totals } = report,
    openRides = rides.filter((r) => r.status === "OPEN"),
    highCrowd = openRides.filter((r) => r.crowd_level === "HIGH").length,
    sortedRides = [...rides].sort((a, b) => {
      if (a.status !== "OPEN" && b.status === "OPEN") return 1;
      if (a.status === "OPEN" && b.status !== "OPEN") return -1;
      return (
        (crowdMeta[b.crowd_level]?.rank || 0) -
          (crowdMeta[a.crowd_level]?.rank || 0) ||
        String(a.name).localeCompare(String(b.name), "vi")
      );
    });
  return (
    <>
      <div className="reportLive">
        <span>● Hiện tại</span>
        <span>
          <b>{stats.visitors_in_park_now}</b> khách trong công viên
        </span>
        <span>
          <b>{highCrowd}</b> trò đang đông
        </span>
        <span>
          <b>{stats.rides_open}</b> trò đang mở
        </span>
      </div>
      <div className="reportGrid">
        <Trend daily={daily} title="Doanh thu ròng" field="revenue" />
        <Trend daily={daily} title="Lượt vào cổng" field="visitors" />
        <section className="totalLine">
          <span>Vé đã bán</span>
          <strong>{number(totals.tickets)}</strong>
        </section>
        <section className="totalLine">
          <span>Tiền đã hoàn</span>
          <strong>{money(totals.refunds)}</strong>
        </section>
        <Split
          rows={report.methods}
          title="Thanh toán theo phương thức"
          currency
        />
        <Split rows={report.types} title="Số vé theo hạng" />
        <section>
          <h2>Trò chơi phổ biến</h2>
          {report.top.length === 0 && <p>Chưa có lượt chơi</p>}
          {report.top.map((r: Row) => (
            <div key={r.name} className="statLine">
              <span>{r.name}</span>
              <b>{number(r.value)} lượt</b>
            </div>
          ))}
        </section>
        <section>
          <h2>Tình trạng trò chơi hiện tại</h2>
          <div className="queueLines">
            {sortedRides.map((r) => {
              const closed = r.status !== "OPEN";
              const info = closed
                ? {
                    label: r.status === "MAINTENANCE" ? "Bảo trì" : "Tạm đóng",
                    color: "#94a3b8",
                  }
                : crowdMeta[r.crowd_level] || crowdMeta.LOW;
              return (
                <div className="statLine" key={r.id}>
                  <i style={{ background: info.color }} />
                  <span>
                    {r.name}
                    {r.requires_booking ? " · Suất cố định" : ""}
                  </span>
                  <b className="crowdTag" style={{ color: info.color }}>
                    {info.label}
                  </b>
                </div>
              );
            })}
          </div>
        </section>
      </div>
      <section>
        <h2>Giao dịch gần đây</h2>
        <div className="scroll">
          <table>
            <thead>
              <tr>
                <th>Thời gian</th>
                <th>Nội dung</th>
                <th>Phương thức</th>
                <th>Số tiền</th>
              </tr>
            </thead>
            <tbody>
              {report.recent.map((r: Row, i: number) => (
                <tr key={i}>
                  <td>
                    {new Date(r.created_at).toLocaleString("vi-VN", {
                      timeZone: "Asia/Ho_Chi_Minh",
                    })}
                  </td>
                  <td>{r.description}</td>
                  <td>{labels[r.method] || r.method}</td>
                  <td>{money(r.amount)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </>
  );
}
