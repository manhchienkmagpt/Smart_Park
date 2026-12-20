import { useEffect, useRef, useState } from "react";
import {
  ArrowLeft,
  LocateFixed,
  Search,
  Minus,
  Plus,
  Route,
  MapPin,
} from "lucide-react";
import { api, type RecordData as Row } from "./api";
import "./park-map.css";

type Junction = { x: number; y: number; zone: string; place: boolean };
type Point = {
  node: string;
  kind: string;
  name: string;
  image_url: string | null;
  ride: Row | null;
  fallback?: string;
};
type Layout = {
  nodes: Record<string, Junction>;
  edges: [string, string][];
  points: Point[];
  reserved: string[];
};
const crowdLabels: Record<string, string> = {
  LOW: "Đang vắng",
  MEDIUM: "Vừa phải",
  HIGH: "Đang đông",
};
const types: Record<string, string> = {
  gate: "Cổng",
  ticket: "Quầy vé",
  food: "Ăn uống",
  wc: "Nhà vệ sinh",
  medical: "Y tế",
  parking: "Bãi xe",
  atm: "ATM",
};
const icons: Record<string, string> = {
  gate: "⚑",
  ticket: "🎟",
  food: "🍴",
  wc: "WC",
  medical: "✚",
  parking: "P",
  atm: "₫",
};
const colors = ["#be6743", "#287b93", "#617b37", "#856199", "#a1752b"];
const status: Record<string, string> = {
  OPEN: "Đang mở",
  CLOSED: "Đóng cửa",
  MAINTENANCE: "Bảo trì",
};
const clean = (s: string) =>
  s
    .toLocaleLowerCase("vi")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d");
const localPhoto = (p: Point) =>
  p.image_url || p.fallback || (p.ride ? "/app/park/img_park_hero.jpg" : "");
function fallbackPhoto(p: Point, target: SVGImageElement | HTMLImageElement) {
  const key = target instanceof HTMLImageElement ? "src" : "href";
  const cover = "/app/park/img_park_hero.jpg";
  const previous = target.getAttribute(key);
  if (previous !== cover)
    target.setAttribute(
      key,
      p.fallback && p.fallback !== previous ? p.fallback : cover,
    );
}
function route(layout: Layout, start: string, end: string) {
  const distances = new Map<string, number>([[start, 0]]),
    previous = new Map<string, string>(),
    pending = new Set(Object.keys(layout.nodes));
  while (pending.size) {
    const a = [...pending].sort(
      (x, y) => (distances.get(x) ?? Infinity) - (distances.get(y) ?? Infinity),
    )[0];
    if (!distances.has(a) || a === end) break;
    pending.delete(a);
    for (const [l, r] of layout.edges) {
      const b = l === a ? r : r === a ? l : null;
      if (!b || !pending.has(b)) continue;
      const p = layout.nodes[a],
        q = layout.nodes[b],
        n = distances.get(a)! + Math.hypot(q.x - p.x, q.y - p.y);
      if (n < (distances.get(b) ?? Infinity)) {
        distances.set(b, n);
        previous.set(b, a);
      }
    }
  }
  if (!distances.has(end)) return [];
  const path = [end];
  while (previous.has(path[0])) path.unshift(previous.get(path[0])!);
  return path;
}
const trees = [
  [32, 36],
  [70, 53],
  [44, 82],
  [139, 46],
  [315, 43],
  [382, 32],
  [554, 46],
  [607, 52],
  [853, 37],
  [896, 66],
  [859, 243],
  [893, 288],
  [843, 313],
  [778, 273],
  [644, 291],
  [553, 335],
  [52, 291],
  [82, 266],
  [136, 296],
  [307, 273],
  [357, 248],
  [49, 518],
  [77, 553],
  [135, 557],
  [227, 596],
  [269, 624],
  [325, 686],
  [665, 629],
  [738, 587],
  [822, 568],
  [853, 522],
  [874, 477],
  [537, 468],
  [379, 475],
  [475, 115],
  [533, 97],
];
function Terrain({ layout }: { layout: Layout }) {
  return (
    <g aria-hidden="true">
      <rect x="-500" y="-500" width="2000" height="1800" fill="#deedce" />
      <defs>
        <pattern
          id="grass"
          width="26"
          height="26"
          patternUnits="userSpaceOnUse"
        >
          <path d="m3 14 2 2 1-4" fill="none" stroke="#91b885" opacity=".35" />
        </pattern>
        <g id="tree">
          <ellipse cy="5" cx="3" rx="13" ry="5" fill="#96b38a" />
          <path d="M0 4v-15" stroke="#866a4f" strokeWidth="4" />
          <path d="M0-35C18-24 15-9 1-6c-16-1-20-14-1-29" fill="#5d9670" />
          <path d="M0-33Q14-23 8-14L0-7Z" fill="#34785e" />
        </g>
      </defs>
      <rect width="940" height="710" fill="url(#grass)" />
      <path
        d="M385 190Q439 141 513 176T572 256Q567 286 530 308T486 401Q439 444 401 394T375 309Q321 238 385 190"
        fill="#a0c6a0"
        stroke="#bed7ad"
        strokeWidth="20"
      />
      <path
        d="M385 190Q439 141 513 176T572 256Q567 286 530 308T486 401Q439 444 401 394T375 309Q321 238 385 190"
        fill="#83c6c7"
        stroke="#d9eee0"
        strokeWidth="6"
      />
      {[211, 249, 280, 348].map((y, i) => (
        <path
          key={y}
          d={`M${405 + (i % 2) * 48} ${y}q12 4 24 0t26 0`}
          fill="none"
          stroke="#c4e6df"
          strokeWidth="3"
        />
      ))}
      {Object.entries(layout.nodes)
        .filter(([, n]) => !n.place)
        .map(([id, n], i) => (
          <g key={id}>
            <ellipse
              cx={n.x}
              cy={n.y}
              rx="157"
              ry="98"
              fill={["#e8dbc0", "#c5e1d3", "#d5e6ac", "#ded5dc", "#f0e4be"][i]}
              stroke="white"
              strokeWidth="2"
              opacity=".85"
            />
          </g>
        ))}
      {trees.map(([x, y], i) => (
        <use
          key={i}
          href="#tree"
          transform={`translate(${x} ${y}) scale(${0.6 + (i % 4) * 0.12})`}
        />
      ))}
      {[10, 7].map((w, i) => (
        <g
          key={w}
          stroke={i ? "#fff3d6" : "#c6b99c"}
          strokeWidth={w}
          strokeLinecap="round"
        >
          {layout.edges.map(([a, b]) => (
            <line
              key={a + b}
              x1={layout.nodes[a].x}
              y1={layout.nodes[a].y}
              x2={layout.nodes[b].x}
              y2={layout.nodes[b].y}
            />
          ))}
        </g>
      ))}
      {[
        [355, 169],
        [570, 216],
        [565, 408],
        [350, 410],
        [400, 524],
      ].map(([x, y]) => (
        <g
          key={x}
          transform={`translate(${x} ${y}) rotate(-15)`}
          stroke="#9f7854"
          strokeWidth="3"
        >
          <path d="M0 0h14M0 4h14M2 5v3m10-3v3" />
        </g>
      ))}
      <text
        x="464"
        y="260"
        textAnchor="middle"
        fill="#377b80"
        fontSize="13"
        fontStyle="italic"
      >
        Hồ Ngọc
      </text>
      {Object.entries(layout.nodes)
        .filter(([, n]) => !n.place)
        .map(([id, n], i) => (
          <text
            key={id}
            x={n.x}
            y={n.y + 5}
            textAnchor="middle"
            fontSize="13"
            fontWeight="800"
            fill={colors[i]}
            stroke="#fffaec"
            strokeWidth="4"
            paintOrder="stroke"
          >
            {n.zone.replace("Vùng ", "").toLocaleUpperCase("vi")}
          </text>
        ))}
    </g>
  );
}
export function ParkMap({
  book,
  back,
  admin = false,
  catalog,
  version = 0,
  native = false,
}: {
  book?: (ride: Row) => void;
  back?: () => void;
  admin?: boolean;
  catalog?: () => void;
  version?: number;
  native?: boolean;
}) {
  const [layout, setLayout] = useState<Layout | null>(null),
    [error, setError] = useState(""),
    [refresh, setRefresh] = useState(0);
  const [selected, select] = useState(""),
    [start, setStart] = useState("4-4"),
    [routing, setRouting] = useState(false);
  const [query, search] = useState(""),
    [zone, filter] = useState(""),
    [kind, setKind] = useState(""),
    [view, setView] = useState({ x: 464, y: 350, w: 950 });
  const [draft, setDraft] = useState<{
    original: string;
    node: string;
    name: string;
    kind: string;
    image_url: string;
  } | null>(null);
  const [saving, busy] = useState(false),
    [message, setMessage] = useState("");
  const [moving, move] = useState<{ x: number; y: number } | null>(null);
  const svg = useRef<SVGSVGElement>(null),
    drag = useRef<{
      x: number;
      y: number;
      vx: number;
      vy: number;
      node: string;
      moved: boolean;
    } | null>(null);
  const pointers = useRef(new Map<number, { x: number; y: number }>()),
    pinch = useRef(0),
    ignoreClick = useRef(false);
  useEffect(() => {
    let active = true,
      seq = 0;
    const load = async () => {
      const id = ++seq;
      try {
        const v = await (native
          ? fetch("/api/v1/park/map").then((r) => {
              if (!r.ok) throw Error("Không tải được bản đồ");
              return r.json();
            })
          : api("/park/map"));
        if (active && id === seq) {
          setLayout(v);
          setError("");
        }
      } catch (e) {
        if (active && id === seq) setError(String(e));
      }
    };
    const resume = () => {
      if (!document.hidden) load();
    };
    document.addEventListener("visibilitychange", resume);
    load();
    const timer = setInterval(() => {
      if (!document.hidden) load();
    }, 12000);
    window.addEventListener("focus", load);
    window.addEventListener("park-update",load);
    return () => {
      active = false;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", resume);
      window.removeEventListener("focus", load);
      window.removeEventListener("park-update",load);
    };
  }, [refresh, version, native]);
  const previousLayout = useRef<Layout | null>(null);
  function relocated(node: string) {
    const old = previousLayout.current?.points.find((p) => p.node === node);
    if (!old || !layout) return node;
    const found = layout.points.find((p) =>
      old.ride
        ? p.ride?.id === old.ride.id
        : p.kind === old.kind && p.name === old.name,
    );
    return found?.node ?? node;
  }
  const destination = relocated(selected);
  const origin = relocated(start);
  useEffect(() => {
    previousLayout.current = layout;
    if (destination !== selected) select(destination);
    if (origin !== start) setStart(origin);
  }, [layout, destination, origin, selected, start]);
  const point = layout?.points.find((p) => p.node === destination);
  useEffect(() => {
    if (!layout || !routing || start !== origin) return;
    if (!layout.points.some((p) => p.node === start))
      setStart(
        layout.points.find((p) => p.kind === "gate")?.node ||
          layout.points[0]?.node ||
          "",
      );
    if (!point) setRouting(false);
  }, [layout, point, start, routing, origin]);
  const zones = layout
    ? [...new Set(Object.values(layout.nodes).map((n) => n.zone))]
    : [];
  const matches = (p: Point) =>
    (!zone || layout!.nodes[p.node].zone === zone) &&
    (!kind || (kind === "ride" ? !!p.ride : !p.ride)) &&
    clean(p.name).includes(clean(query));
  const visible = layout?.points.filter(matches) ?? [];
  const path =
    layout && point && routing && layout.points.some((p) => p.node === start)
      ? route(layout, start, point.node)
      : [];
  const zoom = (factor: number) =>
    setView((v) => ({ ...v, w: Math.max(270, Math.min(1020, v.w * factor)) }));
  function choose(p: Point, focus = false) {
    select(p.node);
    setDraft(null);
    setMessage("");
    if (focus && layout && !routing) {
      const n = layout.nodes[p.node];
      setView({ x: n.x, y: n.y, w: 540 });
    }
  }
  function position(x: number, y: number) {
    const s = svg.current!,
      pt = s.createSVGPoint();
    pt.x = x;
    pt.y = y;
    return pt.matrixTransform(s.getScreenCTM()!.inverse());
  }
  const beginEdit = (p?: Point) => {
    if (!layout) return;
    const node =
      p?.node ||
      Object.keys(layout.nodes).find(
        (k) => layout.nodes[k].place && !layout.reserved.includes(k),
      );
    if (!node) {
      setError("Không còn điểm trống");
      return;
    }
    setDraft({
      original: p?.node || "",
      node,
      name: p?.name || "",
      kind: p?.kind || "food",
      image_url: p?.image_url || "",
    });
    setRouting(false);
    setMessage("");
  };
  async function save(remove = false) {
    if (!draft || saving) return;
    busy(true);
    setError("");
    try {
      await api(
        "/admin/map" + (draft.original ? "/" + draft.original : ""),
        remove ? "DELETE" : draft.original ? "PUT" : "POST",
        remove
          ? undefined
          : {
              node: draft.node,
              name: draft.name,
              kind: draft.kind,
              image_url: draft.image_url.trim() || null,
            },
      );
      select(remove ? "" : draft.node);
      setDraft(null);
      setMessage(remove ? "Đã xóa điểm tiện ích" : "Đã lưu vị trí trên bản đồ");
      setRefresh((n) => n + 1);
    } catch (e) {
      setError(String(e));
    } finally {
      busy(false);
    }
  }
  const compact = !admin && view.w > 600;
  const nameOf = (p: Point) =>
    compact
      ? p.name
          .replace(/^(Vòng quay )/, "")
          .replace(/ (Siêu tốc|Khổng lồ|Mạo hiểm|Bí ẩn|tự do|trên không)$/, "")
          .replace("Cầu trượt nước", "Cầu trượt")
          .replace("Thuyền vượt sóng", "Vượt sóng")
          .replace("Tàu hỏa mini", "Tàu hỏa")
          .replace("Mê cung gương", "Mê cung")
          .replace("Khinh khí cầu", "Khí cầu")
          .replace("Vòng xoay", "Ghế bay")
          .replace("Xe điện Đụng", "Xe đụng")
      : p.name;
  return (
    <div className="parkAtlas">
      <div className="atlasHead">
        {back && (
          <button aria-label="Quay lại" onClick={back}>
            <ArrowLeft size={19} />
          </button>
        )}
        <div>
          {admin && <small>SMART PARK</small>}
          <h2>{admin ? "Quản lý bản đồ" : "Bản đồ công viên"}</h2>
        </div>
        {admin && <button onClick={catalog}>Danh mục trò chơi</button>}
      </div>
      <div className="atlasTools">
        <label>
          <Search size={17} />
          <input
            placeholder="Tìm trò chơi, tiện ích…"
            aria-label="Tìm trên bản đồ"
            value={query}
            onChange={(e) => search(e.target.value)}
          />
        </label>
        <select
          aria-label="Khu vực"
          value={zone}
          onChange={(e) => filter(e.target.value)}
        >
          <option value="">Mọi khu vực</option>
          {zones.map((z) => (
            <option key={z}>{z}</option>
          ))}
        </select>
        <select
          aria-label="Loại điểm"
          value={kind}
          onChange={(e) => setKind(e.target.value)}
        >
          <option value="">Tất cả</option>
          <option value="ride">Trò chơi</option>
          <option value="utility">Tiện ích</option>
        </select>
      </div>
      {error && (
        <p role="alert">
          {error}{" "}
          <button onClick={() => setRefresh((n) => n + 1)}>Thử lại</button>
        </p>
      )}
      {message && <p role="status">{message}</p>}
      {(query || zone || kind) && (
        <div className="atlasMatches">
          {visible.length
            ? visible.map((p) => (
                <button key={p.node} onClick={() => choose(p, true)}>
                  {p.name}
                </button>
              ))
            : "Không có điểm phù hợp"}
        </div>
      )}
      {!layout ? (
        <p>Đang tải sơ đồ…</p>
      ) : (
        <>
          <div className="atlasCanvas">
            <svg
              ref={svg}
              className="atlasSvg"
              viewBox={`${view.x - view.w / 2} ${view.y - view.w * 0.39} ${view.w} ${view.w * 0.78}`}
              aria-label="Sơ đồ các lối đi và trò chơi"
              onPointerDown={(e) => {
                if (e.button !== 0) return;
                const el = e.target as Element;
                drag.current = {
                  x: e.clientX,
                  y: e.clientY,
                  vx: view.x,
                  vy: view.y,
                  node:
                    el.closest("[data-node]")?.getAttribute("data-node") || "",
                  moved: false,
                };
                pointers.current.set(e.pointerId, {
                  x: e.clientX,
                  y: e.clientY,
                });
                if (pointers.current.size === 2) {
                  const [a, b] = [...pointers.current.values()];
                  pinch.current = Math.hypot(a.x - b.x, a.y - b.y);
                }
                ignoreClick.current = false;
              }}
              onPointerMove={(e) => {
                const d = drag.current;
                if (!d || !pointers.current.has(e.pointerId)) return;
                pointers.current.set(e.pointerId, {
                  x: e.clientX,
                  y: e.clientY,
                });
                if (pointers.current.size === 2) {
                  const [a, b] = [...pointers.current.values()],
                    gap = Math.hypot(a.x - b.x, a.y - b.y);
                  if (gap > 0 && pinch.current) zoom(pinch.current / gap);
                  pinch.current = gap;
                  d.moved = true;
                  ignoreClick.current = true;
                  return;
                }
                const dx = e.clientX - d.x,
                  dy = e.clientY - d.y;
                if (Math.abs(dx) + Math.abs(dy) < 4 && !d.moved) return;
                d.moved = true;
                ignoreClick.current = true;
                e.currentTarget.setPointerCapture(e.pointerId);
                if (draft && d.node === draft.original && d.node) {
                  move(position(e.clientX, e.clientY));
                  return;
                }
                const unit = 1 / (svg.current!.getScreenCTM()?.a || 1);
                setView((v) => ({
                  ...v,
                  x: Math.max(0, Math.min(930, d.vx - dx * unit)),
                  y: Math.max(0, Math.min(710, d.vy - dy * unit)),
                }));
              }}
              onPointerCancel={() => {
                move(null);
                drag.current = null;
                pointers.current.clear();
                pinch.current = 0;
              }}
              onPointerUp={(e) => {
                move(null);
                const d = drag.current;
                pointers.current.delete(e.pointerId);
                pinch.current = 0;
                drag.current = null;
                if (!draft || !d?.moved || d.node !== draft.original || !d.node)
                  return;
                const pos = position(e.clientX, e.clientY),
                  keys = Object.keys(layout.nodes).filter(
                    (k) =>
                      layout.nodes[k].place &&
                      (!layout.reserved.includes(k) || k === draft.original),
                  );
                keys.sort(
                  (a, b) =>
                    Math.hypot(
                      layout.nodes[a].x - pos.x,
                      layout.nodes[a].y - pos.y,
                    ) -
                    Math.hypot(
                      layout.nodes[b].x - pos.x,
                      layout.nodes[b].y - pos.y,
                    ),
                );
                if (keys[0]) setDraft({ ...draft, node: keys[0] });
              }}
            >
              <Terrain layout={layout} />
              {path.length > 1 && (
                <polyline
                  points={path
                    .map((k) => layout.nodes[k].x + "," + layout.nodes[k].y)
                    .join(" ")}
                  fill="none"
                  stroke="#007763"
                  strokeWidth="7"
                  strokeLinejoin="round"
                  strokeLinecap="round"
                />
              )}
              {layout.points.map((p) => {
                const n =
                    draft?.original === p.node
                      ? (moving ?? layout.nodes[draft.node])
                      : layout.nodes[p.node],
                  active = p.node === selected,
                  ride = p.ride,
                  img = localPhoto(p);
                return (
                  <g
                    key={p.node}
                    data-node={p.node}
                    transform={`translate(${n.x} ${n.y}) scale(${admin ? 1 : Math.max(1, Math.min(ride ? 1.95 : 1.75, view.w / 465))})`}
                    role="button"
                    tabIndex={0}
                    aria-label={
                      p.name +
                      (ride
                        ? ", " + ride.estimated_wait_minutes + " phút chờ"
                        : "")
                    }
                    opacity={matches(p) ? 1 : 0.23}
                    onClick={() => {
                      if (!ignoreClick.current && !draft) choose(p);
                    }}
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        choose(p, true);
                      }
                    }}
                  >
                    <ellipse cy="3" rx={ride ? 19 : 11} ry="5" fill="#8da789" />
                    <path
                      d="m-6 -5 6 9 6-9"
                      fill={active ? "#f4a72f" : "#fff9e9"}
                    />
                    {ride ? (
                      <>
                        <circle
                          cy="-20"
                          r="21"
                          fill={active ? "#ffa82e" : "#fff"}
                          stroke="#648d78"
                        />
                        <clipPath id={"clip" + p.node}>
                          <circle cy="-20" r="17" />
                        </clipPath>
                        {img && (
                          <image
                            href={img}
                            onError={(e) => fallbackPhoto(p, e.currentTarget)}
                            x="-18"
                            y="-38"
                            width="36"
                            height="36"
                            preserveAspectRatio="xMidYMid slice"
                            clipPath={`url(#clip${p.node})`}
                          />
                        )}
                        <rect
                          x="-16"
                          y="-6"
                          width="32"
                          height="15"
                          rx="6"
                          fill={ride.status === "OPEN" ? "#116d58" : "#756558"}
                        />
                        <text
                          y="5"
                          textAnchor="middle"
                          fontSize={compact ? 11 : 10}
                          fill="white"
                          fontWeight="bold"
                        >
                          {ride.status === "OPEN"
                            ? ride.estimated_wait_minutes + "′"
                            : "Đóng"}
                        </text>
                      </>
                    ) : (
                      <>
                        <circle
                          cy="-8"
                          r="12"
                          fill="#fffdf3"
                          stroke="#859e88"
                        />
                        <text
                          y="-4"
                          textAnchor="middle"
                          fontSize="12"
                          fontWeight="800"
                          fill="#386855"
                        >
                          {icons[p.kind]}
                        </text>
                      </>
                    )}
                    {(ride || active || p.kind === "gate") && (
                      <text
                        textAnchor="middle"
                        y="22"
                        fill="#213f36"
                        fontSize={compact ? 11 : 12}
                        fontWeight="700"
                        stroke="#f7f6e8"
                        strokeWidth="3.3"
                        paintOrder="stroke"
                      >
                        {nameOf(p)}
                      </text>
                    )}
                  </g>
                );
              })}
              {draft &&
                Object.entries(layout.nodes)
                  .filter(
                    ([k, n]) =>
                      n.place &&
                      (!layout.reserved.includes(k) || k === draft.original),
                  )
                  .map(([key, n]) => (
                    <circle
                      key={key}
                      cx={n.x}
                      cy={n.y}
                      r={key === draft.node ? 12 : 7}
                      fill={key === draft.node ? "#ffad33" : "#f7fdee"}
                      stroke="#13755c"
                      strokeWidth="3"
                      pointerEvents={
                        key === draft.node && draft.original ? "none" : "auto"
                      }
                      onClick={() => setDraft({ ...draft, node: key })}
                    />
                  ))}
            </svg>
            <div className="atlasZoom">
              {!admin && <span>Thời gian chờ (phút)</span>}
              <button aria-label="Phóng to" onClick={() => zoom(0.75)}>
                <Plus />
              </button>
              <button aria-label="Thu nhỏ" onClick={() => zoom(1.33)}>
                <Minus />
              </button>
              <button
                aria-label="Toàn cảnh"
                onClick={() => setView({ x: 464, y: 350, w: 950 })}
              >
                <LocateFixed />
              </button>
            </div>
          </div>
          {draft ? (
            <form
              className="atlasEdit"
              onSubmit={(e) => {
                e.preventDefault();
                save();
              }}
            >
              <h3>
                {draft.original
                  ? "Chỉnh điểm trên bản đồ"
                  : "Thêm điểm tiện ích"}
              </h3>
              <label>
                Tên
                <input
                  required
                  maxLength={100}
                  disabled={draft.kind === "ride"}
                  value={draft.name}
                  onChange={(e) => setDraft({ ...draft, name: e.target.value })}
                />
              </label>
              {draft.kind !== "ride" && (
                <label>
                  Loại tiện ích
                  <select
                    value={draft.kind}
                    onChange={(e) =>
                      setDraft({ ...draft, kind: e.target.value })
                    }
                  >
                    {Object.entries(types).map(([k, v]) => (
                      <option key={k} value={k}>
                        {v}
                      </option>
                    ))}
                  </select>
                </label>
              )}
              <label>
                Vị trí trên lối đi
                <select
                  value={draft.node}
                  onChange={(e) => setDraft({ ...draft, node: e.target.value })}
                >
                  {Object.entries(layout.nodes)
                    .filter(
                      ([k, n]) =>
                        n.place &&
                        (k === draft.original || !layout.reserved.includes(k)),
                    )
                    .map(([k, n]) => (
                      <option key={k} value={k}>
                        {n.zone} · {k}
                      </option>
                    ))}
                </select>
              </label>
              <label>
                Ảnh minh họa
                <input
                  value={draft.image_url}
                  placeholder="https://…"
                  onChange={(e) =>
                    setDraft({ ...draft, image_url: e.target.value })
                  }
                />
              </label>
              <small>Kéo ghim hoặc chạm vị trí trống rồi lưu.</small>
              <div>
                <button className="primary" disabled={saving}>
                  Lưu vị trí
                </button>
                <button type="button" onClick={() => setDraft(null)}>
                  Hủy
                </button>
                {draft.original && draft.kind !== "ride" && (
                  <button
                    type="button"
                    onClick={() => {
                      if (confirm("Xóa " + draft.name + " khỏi bản đồ?"))
                        save(true);
                    }}
                  >
                    Xóa tiện ích
                  </button>
                )}
              </div>
            </form>
          ) : (
            <>
              {point ? (
                <div className="atlasDetail">
                  {localPhoto(point) && (
                    <img
                      src={localPhoto(point)}
                      alt=""
                      onError={(e) => fallbackPhoto(point, e.currentTarget)}
                    />
                  )}
                  <div>
                    <small>{layout.nodes[point.node].zone}</small>
                    <h3>{point.name}</h3>
                    <p>
                      {point.ride
                        ? point.ride.status !== "OPEN"
                          ? status[point.ride.status]
                          : [
                              status[point.ride.status],
                              crowdLabels[point.ride.crowd_level || "LOW"] ||
                                "Đang vắng",
                              point.ride.price
                                ? Number(point.ride.price).toLocaleString(
                                    "vi-VN",
                                  ) + " ₫"
                                : "Miễn phí",
                            ].join(" · ")
                        : types[point.kind]}
                    </p>
                  </div>
                  <div className="atlasActions">
                    <button
                      aria-pressed={routing}
                      onClick={() => {
                        setRouting((v) => !v);
                        setView({ x: 464, y: 350, w: 950 });
                        if (!layout.points.some((p) => p.node === start))
                          setStart(layout.points[0].node);
                      }}
                    >
                      <Route size={16} />
                      {routing ? "Ẩn đường đi" : "Xem đường đi"}
                    </button>
                    {point.ride && book && (
                      <button
                        className="primary"
                        onClick={() => book(point.ride!)}
                      >
                        {point.ride.requires_booking
                          ? "Đặt khung giờ"
                          : point.ride.price
                            ? "Mua lượt chơi"
                            : "Xem trò chơi"}
                      </button>
                    )}
                    {admin && (
                      <button onClick={() => beginEdit(point)}>
                        Sửa vị trí
                      </button>
                    )}
                  </div>
                </div>
              ) : (
                <div className="atlasHint">
                  <MapPin size={17} />
                  Chạm vào một điểm để xem chi tiết và đường đi.
                </div>
              )}
              {point && routing && (
                <label className="atlasOrigin">
                  Đi từ
                  <select
                    value={start}
                    onChange={(e) => setStart(e.target.value)}
                  >
                    {layout.points.map((p) => (
                      <option key={p.node} value={p.node}>
                        {p.name}
                      </option>
                    ))}
                  </select>
                  {start === point.node && (
                    <span>Điểm xuất phát trùng điểm đến.</span>
                  )}
                </label>
              )}
              {admin && (
                <button onClick={() => beginEdit()}>
                  <Plus size={16} />
                  Thêm tiện ích
                </button>
              )}
            </>
          )}
        </>
      )}
    </div>
  );
}
