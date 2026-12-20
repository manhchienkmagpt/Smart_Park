import {
  useState,
  useEffect,
  useRef,
  createContext,
  useContext,
  type ReactNode,
  type FormEvent,
} from "react";
import { createRoot } from "react-dom/client";
import {
  FerrisWheel,
  LayoutDashboard,
  Users,
  CalendarDays,
  Ticket,
  RollerCoaster,
  BookOpen,
  Landmark,
  ReceiptText,
  ShieldCheck,
  ScanLine,
  Store,
  LogOut,
  Radio,
  RefreshCw,
  Wallet,
  Footprints,
  Clock,
  X,
  Plus,
  Menu,
  QrCode,
  Copy,
  Check,
  Download,
} from "lucide-react";
import { QRCodeCanvas, QRCodeSVG } from "qrcode.react";
import { api, login, refresh, stream, type RecordData as Row } from "./api";
import "./style.css";
import { mobile } from "./api";
import { Reports, Period } from "./Reports";
import { ParkMap } from "./ParkMap";
import { Map as MapIcon } from "lucide-react";
import { Mobile } from "./Mobile";

const money = (n: number) => Number(n).toLocaleString("vi-VN") + " ₫";
const today = () =>
  new Date().toLocaleDateString("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" });
const fmt = (x: any) =>
  typeof x === "boolean"
    ? x
      ? "Có"
      : "Không"
    : typeof x === "object" && x
      ? JSON.stringify(x)
      : typeof x === "string" && /^\d{4}-\d\d-\d\dT/.test(x)
        ? new Date(x).toLocaleString("vi-VN")
        : (x ?? "—");
const labels: Row = {
  deleted_at: "Ngày xóa",
  capacity: "Sức chứa",
  booked_count: "Đã đặt",
  id: "Mã",
  name: "Tên",
  user_id: "Mã khách",
  sample_code: "Mã khách mẫu",
  role: "Vai trò",
  email: "Email",
  full_name: "Họ tên",
  is_active: "Hoạt động",
  assigned_station_type: "Chốt",
  assigned_ride_id: "Mã trò",
  fast_pass_quota: "Fast-Pass",
  price: "Giá",
  code: "Mã hạng",
  status: "Trạng thái",
  day: "Ngày",
  open_time: "Mở cửa",
  close_time: "Đóng cửa",
  daily_capacity: "Sức chứa",
  available: "Còn lại",
  is_closed: "Nghỉ",
  note: "Ghi chú",
  zone: "Khu vực",
  capacity_per_run: "Sức chứa",
  duration_minutes: "Thời lượng (phút)",
  min_height_cm: "Cao tối thiểu (cm)",
  max_height_cm: "Cao tối đa (cm)",
  description: "Mô tả",
  requires_booking: "Đặt khung giờ cố định",
  crowd_level: "Mức độ đông",
  booking_quota_percent: "Đặt lịch (%)",
  boarding_minutes: "Lên xuống (phút)",
  image_url: "Ảnh HTTPS",
  password: "Mật khẩu",
  amount: "Số tiền",
  total_amount: "Thành tiền",
  payment_method: "Thanh toán",
  visit_date: "Ngày đi",
  created_at: "Thời gian",
  action: "Thao tác",
  detail: "Chi tiết",
  type: "Loại",
  balance_after: "Số dư sau",
  display_name: "Tên kênh",
  provider: "Nhà cung cấp",
  bank_bin: "BIN ngân hàng",
  account_number: "Số tài khoản",
  account_name: "Chủ tài khoản",
  branch: "Chi nhánh",
  transfer_prefix: "Tiền tố",
  merchant_code: "Mã đối tác",
  is_default: "Mặc định",
  secret_key: "Secret key",
  hash_secret: "Hash secret",
  access_key: "Access key",
  webhook_secret: "Webhook secret",
  reference_code: "Mã chuyển khoản",
  method: "Kênh",
  purpose: "Mục đích",
  external_tx_id: "Mã giao dịch ngân hàng",
  ticket_type_name: "Hạng vé",
  order_id: "Đơn",
  party_size: "Số người",
  is_priority: "Ưu tiên",
  start_at: "Bắt đầu",
  end_at: "Kết thúc",
  staff_id: "Nhân viên",
  from_day: "Từ ngày",
  to_day: "Đến ngày",
  interval_minutes: "Bước (phút)",
  start_time: "Bắt đầu",
  end_time: "Kết thúc",
  waiting_count: "Đang chờ",
  price_paid: "Đã trả",
  unlock: "Mở khóa",
  phone: "Điện thoại",
  configured: "Khóa đã lưu",
};
const pages = [
  ["Tổng quan", LayoutDashboard],
  ["Tài khoản", Users],
  ["Hạng vé", Ticket],
  ["Trò chơi", RollerCoaster],
  ["Lịch mở cửa", CalendarDays],
  ["Đơn hàng & vé", BookOpen],
  ["Thanh toán", Landmark],
  ["Sổ giao dịch", ReceiptText],
  ["Nhật ký", ShieldCheck],
  ["Quầy POS", Store],
  ["Tra cứu vé", ScanLine],
  ["Điều phối", Radio],
  ["Đã lưu trữ", BookOpen],
  ["Bản đồ", MapIcon],
] as const;
const C = createContext<{
  user: Row;
  version: number;
  reload: () => void;
  error: (e: any) => void;
  ok: (msg: string) => void;
}>({} as any);
function useLoad(path: string, initial: any = []) {
  const { version, error } = useContext(C);
  const [value, set] = useState<any>(initial);
  useEffect(() => {
    let active = true;
    if (path)
      api(path)
        .then((v) => {
          if (active) set(v);
        })
        .catch((e) => {
          if (active) error(e);
        });
    return () => {
      active = false;
    };
  }, [path, version]);
  return value;
}
function Table({
  rows,
  cols,
  actions,
}: {
  rows: Row[];
  cols: string;
  actions?: (r: Row) => ReactNode;
}) {
  const keys = cols.split(" ");
  const [filter, find] = useState(""),
    [cursor, move] = useState(0);
  const list = filter
    ? rows.filter((row) =>
        keys.some((k) =>
          String(fmt(row[k])).toLowerCase().includes(filter.toLowerCase()),
        ),
      )
    : rows;
  const last = Math.max(0, Math.ceil(list.length / 15) - 1);
  const page = Math.min(cursor, last);
  return (
    <div className="scroll">
      {(rows.length > 10 || filter) && (
        <div className="row">
          <input
            placeholder="Lọc danh sách"
            value={filter}
            onChange={(e) => {
              find(e.target.value);
              move(0);
            }}
          />
          {last > 0 && (
            <>
              <button disabled={!page} onClick={() => move(page - 1)}>
                ‹
              </button>
              <span>
                {page + 1} / {last + 1}
              </span>
              <button disabled={page === last} onClick={() => move(page + 1)}>
                ›
              </button>
            </>
          )}
        </div>
      )}
      <table>
        <thead>
          <tr>
            {keys.map((k) => (
              <th key={k}>{labels[k] || k}</th>
            ))}
            {actions && <th />}
          </tr>
        </thead>
        <tbody>
          {list.slice(page * 15, page * 15 + 15).map((r, i) => (
            <tr key={r.id ?? r.day ?? i}>
              {keys.map((k) => (
                <td key={k}>
                  {[
                    "total_amount",
                    "price",
                    "amount",
                    "balance_after",
                    "price_paid",
                  ].includes(k) ? (
                    money(r[k])
                  ) : k === "status" ? (
                    <span className={"badge " + r[k]}>{r[k]}</span>
                  ) : k === "crowd_level" ? (
                    <span>{crowdText[r[k]] || fmt(r[k])}</span>
                  ) : (
                    fmt(r[k])
                  )}
                </td>
              ))}
              {actions && (
                <td>
                  <div className="flex gap-2">{actions(r)}</div>
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
      {!list.length && <p className="empty">Chưa có dữ liệu</p>}
    </div>
  );
}
function Dialog({
  title,
  close,
  children,
}: {
  title: string;
  close: () => void;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    ref.current?.showModal();
  }, []);
  return (
    <dialog ref={ref} onCancel={close}>
      <div className="row">
        <h2>{title}</h2>
        <button onClick={close} aria-label="Đóng">
          <X size={18} />
        </button>
      </div>
      {children}
    </dialog>
  );
}
const bankNames: Row = {
  "970436": "Vietcombank",
  "970407": "Techcombank",
  "970422": "MB",
  "970418": "BIDV",
  "970416": "ACB",
  "970423": "TPBank",
  "970432": "VPBank",
  "970415": "VietinBank",
  "970403": "Sacombank",
  "970441": "VIB",
};
const crowdText: Row = {
  LOW: "Đang vắng",
  MEDIUM: "Vừa phải",
  HIGH: "Đang đông",
};
const options: Row = {
  zone: [
    "Vùng Phiêu lưu",
    "Vùng Nước",
    "Vùng Gia đình",
    "Vùng Bí ẩn",
    "Vùng Trung tâm",
  ],
  role: ["STAFF", "ADMIN", "VISITOR"],
  assigned_station_type: ["", "GATE", "COUNTER", "RIDE"],
  status: ["OPEN", "MAINTENANCE", "CLOSED"],
  crowd_level: ["LOW", "MEDIUM", "HIGH"],
  provider: ["BANK_VIETQR", "MOMO", "VNPAY"],
  bank_bin: [
    "",
    "970436",
    "970407",
    "970422",
    "970418",
    "970416",
    "970423",
    "970432",
    "970415",
    "970403",
    "970441",
  ],
};
const booleans = [
  "is_default",
  "is_active",
  "is_closed",
  "unlock",
  "requires_booking",
];
const nums =
  "price fast_pass_quota min_height_cm max_height_cm assigned_ride_id daily_capacity capacity_per_run duration_minutes booking_quota_percent boarding_minutes amount interval_minutes".split(
    " ",
  );
function Editor({
  row,
  fields,
  save,
  title,
  close,
  impact,
}: {
  row: Row;
  fields: string;
  save: (v: Row, key: ReturnType<typeof crypto.randomUUID>) => Promise<any>;
  title: string;
  close: () => void;
  impact?: string;
}) {
  const [busy, setBusy] = useState(false),
    [warning, warn] = useState<Row | null>(null),
    [problem, fail] = useState("");
  const { ok } = useContext(C);
  const key = useRef(crypto.randomUUID());
  const rides: Row[] = useLoad(
    fields.includes("assigned_ride_id") ? "/rides" : "",
  );
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    fail("");
    const data = new FormData(e.currentTarget),
      body: Row = {};
    for (const k of fields.split(" ")) {
      const v = data.get(k);
      if (booleans.includes(k)) body[k] = !!v;
      else if (v !== null && v !== "")
        body[k] = nums.includes(k) ? Number(v) : v;
      else if (
        [
          "assigned_station_type",
          "assigned_ride_id",
          "min_height_cm",
          "max_height_cm",
          "image_url",
        ].includes(k)
      )
        body[k] = null;
    }
    if (
      fields.includes("assigned_ride_id") &&
      body.assigned_station_type !== "RIDE"
    )
      body.assigned_ride_id = null;
    try {
      if (
        impact &&
        (body.is_closed || ["CLOSED", "MAINTENANCE"].includes(body.status))
      ) {
        if (!warning) {
          warn(
            await api(
              body.day ? "/admin/schedules/" + body.day + "/impact" : impact,
            ),
          );
          return;
        }
        body.impact_token = warning.impact_token;
        body.cancel_and_refund = true;
      }
      await save(body, key.current);
      ok("Đã lưu thay đổi");
      close();
    } catch (e: any) {
      fail(e.message);
      warn(null);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Dialog title={title} close={close}>
      <form
        onSubmit={submit}
        onChange={() => {
          warn(null);
          key.current = crypto.randomUUID();
        }}
      >
        <div className="fields">
          {fields.split(" ").map((k) => (
            <label key={k}>
              {labels[k]}
              {k === "assigned_ride_id" ? (
                <select name={k} defaultValue={row[k] ?? ""}>
                  <option value="">Chọn trò chơi</option>
                  {rides.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.name}
                    </option>
                  ))}
                </select>
              ) : options[k] ? (
                <select name={k} defaultValue={row[k] ?? ""}>
                  {options[k]
                    .filter(
                      (v: string) => k !== "role" || row.id || v !== "VISITOR",
                    )
                    .map((v: string) => (
                      <option key={v} value={v}>
                        {bankNames[v]
                          ? bankNames[v] + " · " + v
                          : v || "Chưa gán"}
                      </option>
                    ))}
                </select>
              ) : booleans.includes(k) ? (
                <input type="checkbox" name={k} defaultChecked={row[k]} />
              ) : (
                <input
                  name={k}
                  defaultValue={row[k] ?? ""}
                  type={
                    nums.includes(k)
                      ? "number"
                      : k.endsWith("day")
                        ? "date"
                        : k.endsWith("time")
                          ? "time"
                          : k.includes("secret") ||
                              k.endsWith("_key") ||
                              k === "password"
                            ? "password"
                            : k === "email"
                              ? "email"
                              : "text"
                  }
                  min={nums.includes(k) ? 0 : undefined}
                  autoComplete="off"
                />
              )}
            </label>
          ))}
        </div>
        {warning && (
          <aside className="warning">
            Xác nhận hủy {warning.issued} vé, {warning.booked} lịch,{" "}
            {warning.waiting + warning.called} lượt chờ và {warning.holds} lệnh
            giữ chỗ. Hoàn {money(warning.refund_amount)} và {warning.vip_passes}{" "}
            Fast-Pass.
          </aside>
        )}
        {problem && <p className="warning">{problem}</p>}
        <button disabled={busy} className="primary">
          {warning ? "Xác nhận hủy và hoàn tiền" : "Xác nhận"}
        </button>
      </form>
    </Dialog>
  );
}
function Dashboard() {
  const [days, setDays] = useState(30);
  const report = useLoad("/admin/analytics?days=" + days, null),
    stats = useLoad("/admin/stats", {}),
    rides = useLoad("/rides");
  return (
    <>
      <div className="row">
        <p>
          Thống kê {days} ngày gần nhất
          {report?.has_samples && " · Có dữ liệu mẫu"}
        </p>
        <Period days={days} set={setDays} />
      </div>
      <Reports
        report={report?.daily?.length === days ? report : null}
        stats={stats}
        rides={rides}
      />
    </>
  );
}
const config: Record<number, [string, string, string, string, Row]> = {
  1: [
    "/admin/users",
    "full_name email role assigned_station_type assigned_ride_id is_active",
    "full_name email password role assigned_station_type assigned_ride_id",
    "role assigned_station_type assigned_ride_id is_active unlock",
    {},
  ],
  2: [
    "/admin/ticket-types",
    "code name price fast_pass_quota min_height_cm max_height_cm is_active",
    "code name description price fast_pass_quota min_height_cm max_height_cm is_active",
    "name description price fast_pass_quota min_height_cm max_height_cm is_active",
    { is_active: true, fast_pass_quota: 0 },
  ],
  3: [
    "/admin/rides",
    "name zone status crowd_level requires_booking price capacity_per_run",
    "name zone description image_url min_height_cm duration_minutes capacity_per_run price requires_booking crowd_level booking_quota_percent boarding_minutes status",
    "name zone description image_url min_height_cm duration_minutes capacity_per_run price requires_booking crowd_level booking_quota_percent boarding_minutes status",
    {
      price: 0,
      requires_booking: false,
      crowd_level: "LOW",
      booking_quota_percent: 50,
      boarding_minutes: 2,
    },
  ],
  4: [
    "/admin/schedules",
    "day open_time close_time daily_capacity available is_closed note",
    "day open_time close_time daily_capacity is_closed note",
    "open_time close_time daily_capacity is_closed note",
    {
      day: today(),
      open_time: "08:00",
      close_time: "22:00",
      daily_capacity: 2000,
    },
  ],
};
function Catalog({ page }: { page: number }) {
  const [path, cols, create, edit, defaults] = config[page];
  const [query, search] = useState(""),
    [item, set] = useState<Row | null>(null),
    [slots, slot] = useState(false);
  const { user } = useContext(C);
  const [day, setDay] = useState(today());
  const [manage, manageSlots] = useState<Row | null>(null);
  const [offset, offsetBy] = useState(0);
  const data = useLoad(
    page === 6 && user.role !== "ADMIN"
      ? ""
      : page === 3
        ? "/rides"
        : path +
          (page === 1
            ? "?limit=100&offset=" +
              offset +
              "&search=" +
              encodeURIComponent(query)
            : page === 4
              ? "?days=61&start=" + day
              : ""),
  );
  const target = path + "/" + (item?.id ?? item?.day);
  const close = () => {
    set(null);
    slot(false);
  };
  return (
    <>
      {user.role === "ADMIN" && (
        <section>
          <div className="row">
            {page === 1 ? (
              <input
                placeholder="Tìm tên hoặc email"
                value={query}
                onChange={(e) => (offsetBy(0), search(e.target.value))}
              />
            ) : page === 4 ? (
              <input
                type="date"
                value={day}
                onChange={(e) => setDay(e.target.value)}
              />
            ) : (
              <h2>{pages[page][0]}</h2>
            )}
            <button className="primary" onClick={() => set({ ...defaults })}>
              <Plus size={16} />
              Thêm mới
            </button>
          </div>
          <Table
            rows={data}
            cols={cols}
            actions={(r) => (
              <>
                <button onClick={() => set(r)}>Sửa</button>
                {!r.is_default && (
                  <Remove path={path + "/" + (r.id ?? r.day)} />
                )}
                {page === 3 && r.requires_booking && (
                  <button onClick={() => manageSlots(r)}>Khung giờ</button>
                )}
                {page === 3 && r.requires_booking && (
                  <button
                    onClick={() => {
                      slot(true);
                      set(r);
                    }}
                  >
                    Sinh lịch
                  </button>
                )}
                {r.preview && (
                  <QRCodeSVG value={r.preview} size={108} marginSize={3} />
                )}
              </>
            )}
          />
          {page === 1 && (
            <div className="row">
              <button disabled={!offset} onClick={() => offsetBy(offset - 100)}>
                Trước
              </button>
              Trang {1 + offset / 100}
              <button
                disabled={data.length < 100}
                onClick={() => offsetBy(offset + 100)}
              >
                Tiếp
              </button>
            </div>
          )}
          {manage && <Slots ride={manage} close={() => manageSlots(null)} />}
          {item && (
            <Editor
              title={slots ? "Sinh khung giờ 30 phút" : pages[page][0]}
              row={
                slots
                  ? {
                      from_day: today(),
                      to_day: today(),
                      start_time: "08:00",
                      end_time: "22:00",
                      interval_minutes: 30,
                    }
                  : item
              }
              close={close}
              fields={
                slots
                  ? "from_day to_day start_time end_time interval_minutes"
                  : item.id || item.is_closed !== undefined
                    ? edit
                    : create
              }
              impact={
                !slots && ((page === 3 && item.id) || page === 4)
                  ? target + "/impact"
                  : undefined
              }
              save={(v, key) => {
                if (page === 4) {
                  const d = v.day || item.day;
                  delete v.day;
                  return api(path + "/" + d, "PUT", v, key);
                }
                return api(
                  slots ? target + "/slots" : item.id ? target : path,
                  slots || !item.id ? "POST" : "PATCH",
                  v,
                  key,
                );
              }}
            />
          )}
        </section>
      )}
    </>
  );
}

function Reconcile() {
  const [status, setStatus] = useState("");
  const rows = useLoad(
    "/staff/payment-intents" + (status ? "?status=" + status : ""),
  );
  const { user, ok, error } = useContext(C);
  const [item, set] = useState<Row | null>(null);
  function act(path: string) {
    if (confirm("Xác nhận thao tác với lệnh này?"))
      api(path, "POST")
        .then(() => ok("Đã xử lý"))
        .catch(error);
  }
  return (
    <section>
      <div className="row">
        <h2>Đối soát chuyển khoản</h2>
        <select value={status} onChange={(e) => setStatus(e.target.value)}>
          <option value="">Chờ xử lý</option>
          {["PENDING", "REVIEW", "EXPIRED", "CANCELLED", "SUCCEEDED"].map(
            (s) => (
              <option key={s}>{s}</option>
            ),
          )}
        </select>
      </div>
      <Table
        rows={rows}
        cols="reference_code amount method purpose status external_tx_id"
        actions={(r) =>
          r.status !== "SUCCEEDED" && (
            <>
              <button onClick={() => set(r)}>Xác nhận</button>
              {r.status === "PENDING" && (
                <>
                  <button
                    onClick={() =>
                      act("/staff/payment-intents/" + r.id + "/reject")
                    }
                  >
                    Từ chối
                  </button>
                  {user.role === "ADMIN" && r.simulation_enabled && (
                    <button
                      onClick={() =>
                        act(
                          "/admin/payment-intents/" +
                            r.id +
                            "/simulate-webhook",
                        )
                      }
                    >
                      Giả lập
                    </button>
                  )}
                </>
              )}
            </>
          )
        }
      />
      {item && (
        <Editor
          title={
            item.status === "REVIEW"
              ? "Tiền đến muộn · Ghi có vào ví"
              : item.reference_code + " · " + money(item.amount)
          }
          row={item}
          close={() => set(null)}
          fields="external_tx_id"
          save={(v, key) =>
            api(
              "/staff/payment-intents/" + item.id + "/approve",
              "POST",
              v,
              key,
            )
          }
        />
      )}
    </section>
  );
}
function POS() {
  const { ok, error } = useContext(C);
  const [who, find] = useState<Row[]>([]),
    [client, set] = useState<Row | null>(null),
    [qty, change] = useState<Row>({}),
    [day, date] = useState(today()),
    [topup, amount] = useState(100000),
    [busy, lock] = useState(false);
  const types: Row[] = useLoad("/ticket-types");
  const items = types
    .filter((t) => qty[t.id])
    .map((t) => ({ ticket_type_id: t.id, quantity: qty[t.id] }));
  const total = types.reduce((s, t) => s + t.price * (qty[t.id] || 0), 0);
  const key = useRef(crypto.randomUUID());
  async function charge(wallet: boolean) {
    if (
      !client ||
      !confirm(
        "Đã nhận " +
          money(wallet ? topup : total) +
          " của " +
          client.full_name +
          "?",
      )
    )
      return;
    lock(true);
    try {
      await api(
        "/staff/pos/" + (wallet ? "topup" : "orders"),
        "POST",
        {
          user_id: client.id,
          ...(wallet ? { amount: topup } : { visit_date: day, items }),
        },
        key.current,
      );
      key.current = crypto.randomUUID();
      change({});
      ok("Đã ghi nhận tiền mặt");
    } catch (e) {
      error(e);
    } finally {
      lock(false);
    }
  }
  return (
    <section onChange={() => (key.current = crypto.randomUUID())}>
      <form
        className="row"
        onSubmit={(e) => {
          e.preventDefault();
          set(null);
          api(
            "/staff/customers?search=" +
              encodeURIComponent(
                String(new FormData(e.currentTarget).get("q")),
              ),
          )
            .then(find)
            .catch(error);
        }}
      >
        <input placeholder="Email hoặc số điện thoại" name="q" required />
        <button className="primary">Tìm khách</button>
      </form>
      <Table
        rows={who}
        cols="full_name email phone"
        actions={(r) => (
          <button
            onClick={() => {
              set(r);
              key.current = crypto.randomUUID();
            }}
          >
            Chọn
          </button>
        )}
      />
      {client && (
        <>
          <h2>
            {client.full_name} · #{client.id}
          </h2>
          <div className="row">
            <label>
              Ngày tham quan
              <input
                type="date"
                min={today()}
                value={day}
                onChange={(e) => date(e.target.value)}
              />
            </label>
          </div>
          {types.map((t) => (
            <div key={t.id} className="row">
              {t.name} · {money(t.price)}
              <input
                type="number"
                min={0}
                max={10}
                value={qty[t.id] || 0}
                onChange={(e) =>
                  change({ ...qty, [t.id]: Number(e.target.value) })
                }
              />
            </div>
          ))}
          <button
            disabled={!total || busy}
            className="primary"
            onClick={() => charge(false)}
          >
            Bán vé · {money(total)}
          </button>
          <hr />
          <div className="row">
            <input
              type="number"
              value={topup}
              onChange={(e) => amount(Number(e.target.value))}
            />
            <button disabled={busy} onClick={() => charge(true)}>
              Nạp tiền mặt vào ví
            </button>
          </div>
        </>
      )}
    </section>
  );
}
function Lookup({ orders }: { orders: boolean }) {
  const [id, set] = useState(""),
    [filter, day] = useState("");
  const { user, ok, error } = useContext(C);
  const list = useLoad(
    orders
      ? "/admin/tickets?limit=100" + (filter ? "&visit_date=" + filter : "")
      : "",
  );
  const all = useLoad(orders ? "/admin/orders?limit=100" : "");
  const detail = useLoad(
    id ? "/staff/tickets/lookup?ticket_id=" + id : "",
    null,
  );
  function act(path: string) {
    if (confirm("Xác nhận thao tác vé #" + id + "?"))
      api(path, "POST")
        .then(() => ok("Thành công"))
        .catch(error);
  }
  return (
    <>
      <section>
        <form
          className="row"
          onSubmit={(e) => {
            e.preventDefault();
            set(String(new FormData(e.currentTarget).get("id")));
          }}
        >
          <input name="id" type="number" min="1" placeholder="Mã vé" required />
          <button className="primary">Tra cứu</button>
        </form>
        {detail && detail.ticket.id === Number(id) && (
          <>
            <Table
              rows={[detail.ticket]}
              cols="id order_id visit_date ticket_type_name status price_paid"
            />
            <Table rows={detail.gate_logs} cols="action staff_id created_at" />
            <div className="row">
              {user.role === "ADMIN" && (
                <button onClick={() => act("/admin/tickets/" + id + "/refund")}>
                  Hoàn tiền
                </button>
              )}
              {user.assigned_station_type !== "COUNTER" && (
                <button
                  onClick={() =>
                    act("/staff/tickets/" + id + "/manual-checkin")
                  }
                >
                  Check-in thủ công
                </button>
              )}
            </div>
          </>
        )}
      </section>
      {orders && (
        <>
          <section>
            <div className="row">
              <h2>Vé tham quan</h2>
              <input
                type="date"
                value={filter}
                onChange={(e) => day(e.target.value)}
              />
            </div>
            <Table
              rows={list}
              cols="id order_id visit_date ticket_type_name status price_paid"
              actions={(r) => (
                <button
                  onClick={() => {
                    set(String(r.id));
                    window.scrollTo(0, 0);
                  }}
                >
                  Chi tiết
                </button>
              )}
            />
          </section>
          <section>
            <h2>Đơn hàng</h2>
            <Table
              rows={all}
              cols="id user_id visit_date total_amount payment_method created_at"
            />
          </section>
        </>
      )}
    </>
  );
}
function Board() {
  const { user, error, ok } = useContext(C);
  const rides: Row[] = useLoad("/rides");
  const [ride, set] = useState(user.assigned_ride_id);
  const path = "/staff/rides/" + ride;
  const board = useLoad(ride ? path + "/board" : "", {});
  const activeRide = rides.find((r) => String(r.id) === String(ride));
  const setCrowd = (level: "LOW" | "MEDIUM" | "HIGH") =>
    api(path + "/crowd-level", "PATCH", { crowd_level: level })
      .then(() => ok("Đã cập nhật mức độ đông: " + crowdText[level]))
      .catch(error);
  return (
    <section>
      <div className="row">
        <select
          value={ride || ""}
          disabled={user.role !== "ADMIN"}
          onChange={(e) => set(e.target.value)}
        >
          <option value="">Chọn trò chơi</option>
          {rides.map((r) => (
            <option key={r.id} value={r.id}>
              {r.name}
            </option>
          ))}
        </select>
        {activeRide && (
          <div className="flex gap-2 flex-wrap items-center">
            <span>Mức độ đông:</span>
            {(["LOW", "MEDIUM", "HIGH"] as const).map((lvl) => (
              <button
                key={lvl}
                className={activeRide.crowd_level === lvl ? "primary" : ""}
                onClick={() => setCrowd(lvl)}
              >
                {crowdText[lvl]}
              </button>
            ))}
          </div>
        )}
      </div>
      <h2>Vé lượt trò chơi đã mua hôm nay</h2>
      <Table
        rows={board.entries || []}
        cols="id sample_code party_size is_priority status"
      />
      <h2>Lịch đặt khung giờ sắp tới</h2>
      <Table rows={board.bookings || []} cols="id party_size start_at end_at" />
    </section>
  );
}
function Logs({ audit }: { audit: boolean }) {
  const [q, set] = useState("");
  const rows = useLoad(
    (audit ? "/admin/audit-logs" : "/admin/transactions") +
      "?limit=100" +
      (q ? (audit ? "&action=" : "&user_id=") + encodeURIComponent(q) : ""),
  );
  return (
    <section>
      <input
        placeholder={audit ? "Lọc theo thao tác" : "Mã khách"}
        onChange={(e) => set(e.target.value.toUpperCase())}
      />
      <Table
        rows={rows}
        cols={
          audit
            ? "created_at user_id action detail"
            : "created_at user_id type amount balance_after description"
        }
      />
    </section>
  );
}
function Logo() {
  return (
    <div className="logo">
      <FerrisWheel size={32} /> Smart Park
    </div>
  );
}
function App() {
  const [user, set] = useState<Row | null>(null),
    [version, bump] = useState(0),
    [page, go] = useState(0),
    [live, status] = useState(false),
    [message, note] = useState(""),
    [open, toggle] = useState(false),
    [qrOpen, openQr] = useState(false),
    [loading, wait] = useState(true);
  const allowed =
    user?.role === "ADMIN"
      ? pages.map((_, i) => i)
      : user?.assigned_station_type === "COUNTER"
        ? [9, 10, 6]
        : user?.assigned_station_type === "RIDE"
          ? [11]
          : user?.assigned_station_type === "GATE"
            ? [10]
            : [];
  const current = allowed.includes(page) ? page : allowed[0];
  const reload = () => bump((n) => n + 1);
  function error(e: any) {
    note(e.message || "Không kết nối được máy chủ");
  }
  function ok(msg: string) {
    note(msg);
    reload();
  }
  useEffect(() => {
    const clear = () => set(null);
    window.addEventListener("signedout", clear);
    refresh()
      .then((valid) => (valid ? api("/users/me").then(set) : undefined))
      .catch(error)
      .finally(() => wait(false));
    return () => window.removeEventListener("signedout", clear);
  }, []);
  useEffect(() => {
    if (!user) return;
    const c = new AbortController();
    let timer: number;
    stream(
      c.signal,
      () => {
        clearTimeout(timer);
        timer = window.setTimeout(reload, 250);
      },
      status,
    );
    return () => {
      c.abort();
      clearTimeout(timer);
    };
  }, [user]);
  useEffect(() => {
    const t = setTimeout(() => note(""), 5000);
    return () => clearTimeout(t);
  }, [message]);
  if (location.pathname === "/payment-result")
    return (
      <section>
        <h2>Smart Park</h2>Quay lại ứng dụng để xem trạng thái thanh toán.
      </section>
    );
  if (loading) return <main>Đang kết nối…</main>;
  if (mobile)
    return (
      <C.Provider value={{ user: user || {}, version, reload, error, ok }}>
        <Mobile
          {...{ user, set, live, message, version, ok, error, reload }}
          board={
            user?.assigned_station_type === "COUNTER" ? (
              <>
                <POS />
                <Reconcile />
              </>
            ) : user?.assigned_station_type === "RIDE" ? (
              <Board />
            ) : null
          }
        />
      </C.Provider>
    );
  if (!user)
    return (
      <div className="entry">
        <form
          onSubmit={async (e) => {
            e.preventDefault();
            try {
              const u = await login(
                Object.fromEntries(new FormData(e.currentTarget)),
              );
              set(u);
              go(u.role === "ADMIN" ? 0 : -1);
              note("");
            } catch (e) {
              error(e);
            }
          }}
        >
          <Logo />
          <h1>Đăng nhập</h1>
          <p>Cổng vận hành dành cho nhân viên và quản trị viên</p>
          <div className="flex gap-4 flex-wrap">
            <a className="underline" href="/app/">
              Mở ứng dụng khách tham quan
            </a>
            <a className="underline" href="/install">
              QR kết nối điện thoại
            </a>
          </div>
          <label>
            Email
            <input name="email" type="email" required autoComplete="username" />
          </label>
          <label>
            Mật khẩu
            <input
              name="password"
              type="password"
              required
              autoComplete="current-password"
            />
          </label>
          {message && <p className="warning">{message}</p>}
          <button className="primary">Đăng nhập</button>
        </form>
      </div>
    );
  return (
    <C.Provider value={{ user, version, reload, error, ok }}>
      <nav className={open ? "visibleNav" : ""}>
        <Logo />
        {allowed.map((i) => {
          const [name, Icon] = pages[i];
          return (
            <button
              key={i}
              className={i === current ? "active" : ""}
              onClick={() => {
                go(i);
                toggle(false);
              }}
            >
              <Icon size={18} />
              {name}
            </button>
          );
        })}
        <footer>
          <b>{user.full_name}</b>
          <p>{user.assigned_station_type || user.role}</p>
          <button
            onClick={() =>
              api("/auth/web/logout", "POST")
                .then(() => set(null))
                .catch(error)
            }
          >
            <LogOut size={17} />
            Đăng xuất
          </button>
        </footer>
      </nav>
      <main>
        <header className="row">
          <button className="mobile" onClick={() => toggle(!open)}>
            <Menu />
          </button>
          <div>
            <p>
              {new Date().toLocaleDateString("vi-VN", {
                weekday: "long",
                day: "numeric",
                month: "long",
                year: "numeric",
              })}
            </p>
            <h1>{pages[current]?.[0] || "Chưa được phân công"}</h1>
          </div>
          <div className="flex items-center gap-3">
            <small>{live ? "● Trực tuyến" : "Đang kết nối"}</small>
            <button
              aria-label="QR kết nối điện thoại"
              title="Hiện mã QR kết nối điện thoại"
              onClick={() => openQr(true)}
            >
              <QrCode size={16} />
              QR điện thoại
            </button>
            <button aria-label="Làm mới" onClick={reload}>
              <RefreshCw size={16} />
            </button>
          </div>
        </header>
        {message && <div role="status">{message}</div>}
        {current === 0 ? (
          <Dashboard />
        ) : current === 13 ? (
          <ParkMap admin version={version} catalog={() => go(3)} />
        ) : current === 12 ? (
          <Archive />
        ) : current === 6 ? (
          <>
            {user.role === "ADMIN" && <Settlement />}
            <Reconcile />
          </>
        ) : config[current] ? (
          <Catalog key={current} page={current} />
        ) : current === 5 || current === 10 ? (
          <Lookup key={current} orders={current === 5} />
        ) : current === 9 ? (
          <POS />
        ) : current === 11 ? (
          <Board />
        ) : current === 7 || current === 8 ? (
          <Logs key={current} audit={current === 8} />
        ) : (
          <section>Liên hệ quản trị viên để nhận chốt trực.</section>
        )}
        {qrOpen && (
          <Dialog title="Kết nối điện thoại qua QR" close={() => openQr(false)}>
            <ConnectQrPanel />
          </Dialog>
        )}
      </main>
    </C.Provider>
  );
}
type ConnectInfo = {
  server_url: string;
  app_url: string;
  deep_link: string;
  ca_sha256?: string;
  updated_at?: string;
};

function parseConnectInfo(rawUrl: string, rawFp = ""): ConnectInfo | null {
  try {
    const url = new URL(rawUrl, location.origin);
    if (
      url.protocol !== "https:" ||
      url.username ||
      url.password ||
      !url.hostname ||
      (url.pathname !== "/" && url.pathname !== "/app/" && url.pathname !== "/app")
    ) {
      return null;
    }
    const isIpv4 = /^([0-9]{1,3}\.){3}[0-9]{1,3}$/.test(url.hostname);
    const isLanHost = /^[a-z0-9.-]+$/i.test(url.hostname);
    if (!isIpv4 && !isLanHost) return null;
    const fp = /^[0-9a-f]{64}$/i.test(rawFp.trim())
      ? rawFp.trim().toLowerCase()
      : "";
    const server_url = `${url.origin}/`;
    const app_url = `${url.origin}/app/`;
    const params = new URLSearchParams({ url: server_url });
    if (fp) params.set("fp", fp);
    return {
      server_url,
      app_url,
      deep_link: `smartpark://connect?${params.toString()}`,
      ca_sha256: fp || undefined,
    };
  } catch {
    return null;
  }
}

function ConnectQrPanel({
  queryUrl,
  queryFp,
}: {
  queryUrl?: string;
  queryFp?: string;
}) {
  const [info, setInfo] = useState<ConnectInfo | null>(() =>
    queryUrl ? parseConnectInfo(queryUrl, queryFp) : null,
  );
  const [status, setStatus] = useState<"loading" | "ready" | "invalid" | "missing">(
    () =>
      queryUrl
        ? parseConnectInfo(queryUrl, queryFp)
          ? "ready"
          : "invalid"
        : "loading",
  );
  const [mode, setMode] = useState<"universal" | "deeplink">("universal");
  const [copied, setCopied] = useState(false);
  const [qrImg, setQrImg] = useState("");
  const canvasRef = useRef<HTMLCanvasElement>(null);

  const loadRuntime = () => {
    setStatus("loading");
    fetch("/connect-info.json", { cache: "no-store" })
      .then((r) => (r.ok ? r.json() : null))
      .then((data) => {
        if (data?.app_url) {
          const parsed = parseConnectInfo(data.app_url, data.ca_sha256 || "");
          if (parsed) {
            setInfo({ ...parsed, updated_at: data.updated_at });
            setStatus("ready");
            return;
          }
        }
        if (
          location.hostname !== "localhost" &&
          location.hostname !== "127.0.0.1"
        ) {
          const fallback = parseConnectInfo(location.origin + "/app/");
          if (fallback) {
            setInfo(fallback);
            setStatus("ready");
            return;
          }
        }
        setInfo(null);
        setStatus("missing");
      })
      .catch(() => {
        setInfo(null);
        setStatus("missing");
      });
  };

  useEffect(() => {
    if (!queryUrl) loadRuntime();
  }, [queryUrl]);

  const qrValue = info
    ? mode === "deeplink"
      ? info.deep_link
      : info.app_url
    : "";

  useEffect(() => {
    if (!qrValue || !canvasRef.current) {
      setQrImg("");
      return;
    }
    try {
      setQrImg(canvasRef.current.toDataURL("image/png"));
    } catch {
      setQrImg("");
    }
  }, [qrValue, status]);

  if (status === "loading") {
    return <p>Đang tải thông tin kết nối máy chủ…</p>;
  }
  if (status === "invalid") {
    return <p>Địa chỉ không hợp lệ</p>;
  }
  if (status === "missing" || !info) {
    return (
      <div className="flex flex-col gap-3">
        <p>
          Chưa có địa chỉ IP LAN hiện tại. Hãy chạy{" "}
          <code>Start-SmartPark.cmd</code> trên máy chủ để tự động cập nhật
          chứng chỉ TLS cho IP mới và sinh mã QR.
        </p>
        <button type="button" className="primary" onClick={loadRuntime}>
          <RefreshCw size={15} /> Kiểm tra lại
        </button>
      </div>
    );
  }

  const copyUrl = () => {
    navigator.clipboard?.writeText(info.server_url).then(() => {
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    });
  };

  const downloadQr = () => {
    const src = canvasRef.current;
    if (!src) return;
    const hostSlug = info.server_url
      .replace(/^https?:\/\//, "")
      .replace(/[^a-zA-Z0-9.-]+/g, "_")
      .replace(/_+$/, "");
    const suffix = mode === "deeplink" ? "android" : "connect";
    const fileName = `SmartPark-${suffix}-${hostSlug}.png`;
    src.toBlob((blob) => {
      if (!blob) return;
      const objUrl = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = objUrl;
      a.download = fileName;
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(objUrl), 2000);
    }, "image/png");
  };

  const tabStyle = (active: boolean) => ({
    padding: "10px 16px",
    borderRadius: 14,
    border: active ? "1.5px solid #0f172a" : "1.5px solid #cbd5e1",
    background: active ? "#0f172a" : "#ffffff",
    color: active ? "#ffffff" : "#0f172a",
    fontWeight: 700 as const,
    cursor: "pointer" as const,
  });

  return (
    <div className="flex flex-col gap-3 items-center text-center">
      <div className="flex gap-2 flex-wrap justify-center">
        <button
          type="button"
          style={tabStyle(mode === "universal")}
          onClick={() => setMode("universal")}
        >
          QR chuẩn (App Android &amp; iPhone)
        </button>
        <button
          type="button"
          style={tabStyle(mode === "deeplink")}
          onClick={() => setMode("deeplink")}
        >
          Camera Android (Mở nhanh App)
        </button>
      </div>

      <div
        style={{
          background: "#ffffff",
          padding: 12,
          borderRadius: 16,
          border: "1px solid #e2e8f0",
        }}
      >
        <QRCodeCanvas
          ref={canvasRef}
          value={qrValue}
          size={512}
          marginSize={4}
          style={{ display: "none" }}
        />
        {qrImg ? (
          <img
            src={qrImg}
            alt="Mã QR kết nối Smart Park"
            width={240}
            height={240}
            style={{ display: "block", width: 240, height: 240 }}
          />
        ) : (
          <QRCodeSVG value={qrValue} size={240} marginSize={4} />
        )}
      </div>

      <div className="flex items-center gap-2 flex-wrap justify-center">
        <a href={info.app_url} className="underline">
          {info.server_url}
        </a>
        <button type="button" onClick={copyUrl}>
          {copied ? <Check size={14} /> : <Copy size={14} />}
          {copied ? "Đã chép" : "Sao chép"}
        </button>
        <button type="button" onClick={downloadQr}>
          <Download size={14} />
          Tải ảnh QR
        </button>
      </div>

      {info.ca_sha256 && (
        <small style={{ wordBreak: "break-all", opacity: 0.85 }}>
          CA SHA-256: <code>{info.ca_sha256}</code>
        </small>
      )}

      {mode === "universal" ? (
        <div style={{ textAlign: "left", width: "100%" }}>
          <p>
            <strong>Android (App Smart Park):</strong> Mở ứng dụng → bấm{" "}
            <strong>Quét QR</strong> (ở màn Đăng nhập, màn Mất kết nối hoặc Tài
            khoản) để quét trực tiếp hoặc chọn <strong>ảnh QR đã tải về</strong>{" "}
            từ thư viện.
          </p>
          <p>
            <strong>iPhone (Safari PWA):</strong> Quét bằng Camera iPhone (hoặc
            nhấn giữ vào ảnh QR để lưu vào Ảnh) → mở Safari → Chia sẻ → Thêm vào
            Màn hình chính.
          </p>
        </div>
      ) : (
        <p style={{ textAlign: "left", width: "100%" }}>
          <strong>Quét bằng ứng dụng Camera mặc định trên Android:</strong>{" "}
          Điện thoại sẽ mở thẳng Smart Park và hiện hộp thoại xác nhận chuyển
          sang máy chủ mới (tự kiểm tra dấu vân tay CA).
        </p>
      )}
    </div>
  );
}

function Install() {
  const params = new URLSearchParams(location.search);
  const queryUrl = params.get("url") || undefined;
  const queryFp = params.get("fp") || undefined;
  return (
    <div className="phone">
      <section>
        <Logo />
        <h1>Kết nối điện thoại</h1>
        <p>
          Kết nối điện thoại cùng Wi-Fi với máy chủ. Kiểm tra đúng địa chỉ bên
          dưới trước khi xác nhận.
        </p>
        <ConnectQrPanel queryUrl={queryUrl} queryFp={queryFp} />
      </section>
    </div>
  );
}
if (location.pathname === "/native-map") {
  document.documentElement.dataset.park = window.matchMedia(
    "(prefers-color-scheme:dark)",
  ).matches
    ? "dark"
    : "light";
}
createRoot(document.getElementById("root")!).render(
  location.pathname === "/native-map" ? (
    <div className="phone">
      <ParkMap
        native
        back={() => location.assign("smartpark://back")}
        book={(r) => location.assign("smartpark://ride/" + r.id)}
      />
    </div>
  ) : location.pathname === "/install" ? (
    <Install />
  ) : (
    <App />
  ),
);

// Lucian UX/UI Prompt #436 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#436
function Remove({ path }: { path: string }) {
  const [info, set] = useState<Row | null>(null),
    [busy, wait] = useState(false);
  const { ok, error } = useContext(C);
  return (
    <>
      <button
        className="danger"
        onClick={() =>
          api(path + "/delete-impact")
            .then(set)
            .catch(error)
        }
      >
        Xóa
      </button>
      {info && (
        <Dialog title="Xác nhận xóa" close={() => set(null)}>
          <h3>{info.name}</h3>
          <p>{info.history} bản ghi liên quan</p>
          {info.blocked.length ? (
            <p role="alert">{info.blocked.join(" · ")}</p>
          ) : (
            <p>
              {info.mode === "archive"
                ? "Mục này sẽ chuyển vào Đã lưu trữ. Lịch sử vẫn được giữ."
                : "Dữ liệu sẽ bị xóa vĩnh viễn. Bạn không thể hoàn tác."}
            </p>
          )}
          {path.includes("schedules") && <p>Ngày này sẽ dùng lịch mặc định.</p>}
          <div className="row">
            <button onClick={() => set(null)}>Hủy</button>
            {!info.blocked.length && (
              <button
                className="destroy"
                disabled={busy}
                onClick={async () => {
                  wait(true);
                  try {
                    await api(path + "?mode=" + info.mode, "DELETE");
                    ok(info.mode === "archive" ? "Đã lưu trữ" : "Đã xóa");
                  } catch (e) {
                    error(e);
                  } finally {
                    wait(false);
                    set(null);
                  }
                }}
              >
                Xác nhận xóa
              </button>
            )}
          </div>
        </Dialog>
      )}
    </>
  );
}
function Archive() {
  const rows = useLoad("/admin/archive"),
    destinations = useLoad("/admin/settlement-archive"),
    { ok, error } = useContext(C);
  const types: Row = {
    users: "Tài khoản",
    "ticket-types": "Hạng vé",
    rides: "Trò chơi",
    slots: "Khung giờ",
    schedules: "Lịch",
    settlement: "Tài khoản nhận tiền",
  };
  return (
    <section>
      <Table
        rows={[...rows, ...destinations].map((r: Row) => ({
          ...r,
          type: types[r.kind],
        }))}
        cols="type name deleted_at"
        actions={(r) => (
          <button
            onClick={() =>
              confirm("Khôi phục " + r.name + "?") &&
              api(
                r.kind === "settlement"
                  ? "/admin/settlement-archive/" + r.key + "/restore"
                  : "/admin/archive/" + r.kind + "/" + r.key + "/restore",
                "POST",
              )
                .then(() => ok("Đã khôi phục"))
                .catch(error)
            }
          >
            Khôi phục
          </button>
        )}
      />
    </section>
  );
}
function Slots({ ride, close }: { ride: Row; close: () => void }) {
  const [day, set] = useState(today()),
    { ok, error } = useContext(C);
  const rows = useLoad("/admin/rides/" + ride.id + "/slots?day=" + day);
  return (
    <Dialog title={ride.name} close={close}>
      <input type="date" value={day} onChange={(e) => set(e.target.value)} />
      <Table
        rows={rows}
        cols="start_at capacity booked_count"
        actions={(r) => (
          <>
            <button
              onClick={() => {
                const v = prompt("Sức chứa khung giờ", r.capacity);
                if (v)
                  api("/admin/slots/" + r.id, "PATCH", { capacity: Number(v) })
                    .then(() => ok("Đã lưu"))
                    .catch(error);
              }}
            >
              Sửa
            </button>
            <Remove path={"/admin/slots/" + r.id} />
          </>
        )}
      />
    </Dialog>
  );
}
function Settlement() {
  const cfg = useLoad("/admin/payment-methods", null),
    dest = useLoad("/admin/settlement-account", null);
  const { ok, error } = useContext(C);
  const [edit, set] = useState(false),
    [preview, qr] = useState(""),
    [issue, fail] = useState(""),
    [advanced, configure] = useState<Row | null>(null);
  if (!cfg) return <section>Đang tải cấu hình…</section>;
  const path = "/admin/settlement-account";
  const rows: Row[] = [
    ...cfg.channels,
    {
      provider: "WALLET",
      display_name: "Ví Smart Park · mua vé",
      ready: true,
      is_active: cfg.wallet,
    },
    {
      provider: "LINKED",
      display_name: "Nguồn tiền liên kết",
      ready: cfg.simulation,
      is_active: cfg.linked,
    },
  ];
  const banks = Object.entries(cfg.banks) as [string, string][];
  return (
    <>
      <section>
        <div className="row">
          <h2>Tài khoản nhận tiền</h2>
          <button
            className="primary"
            onClick={() => {
              set(true);
              qr("");
              fail("");
            }}
          >
            {dest ? "Sửa tài khoản" : "Thêm tài khoản nhận tiền"}
          </button>
        </div>
        {dest ? (
          <div className="row">
            <div>
              <h3>
                {dest.bank_name} · {dest.account_number}
              </h3>
              <p>
                {dest.account_name ||
                  "Bản nháp · Bổ sung tên chủ tài khoản để bật nhận tiền"}
              </p>
              <p>{dest.is_active ? "Đang nhận chuyển khoản" : "Đang tắt"}</p>
            </div>
            <button
              className="danger"
              onClick={() =>
                confirm(
                  "Xóa tài khoản " +
                    dest.account_number +
                    "? Lệnh mới sẽ ngừng nhận tiền qua tài khoản này. Lịch sử giao dịch vẫn được giữ.",
                ) &&
                api(path + "?cid=" + dest.id, "DELETE")
                  .then(() => ok("Đã xóa tài khoản nhận tiền"))
                  .catch(error)
              }
            >
              Xóa tài khoản
            </button>
          </div>
        ) : (
          <p>Thêm tài khoản ngân hàng để nhận chuyển khoản VietQR.</p>
        )}
        {edit && (
          <Dialog title="Tài khoản thụ hưởng" close={() => set(false)}>
            <form
              onChange={() => qr("")}
              onSubmit={async (e) => {
                e.preventDefault();
                const fields = Object.fromEntries(
                  new FormData(e.currentTarget),
                );
                const entry = banks.find(
                  ([bin, name]) => name === fields.bank || bin === fields.bank,
                );
                if (!entry) {
                  fail("Chọn ngân hàng trong danh sách");
                  return;
                }
                const body = {
                  bank_bin: entry[0],
                  account_name: fields.account_name,
                  account_number: fields.account_number,
                };
                try {
                  fail("");
                  if (!preview) {
                    qr((await api(path + "/preview", "POST", body)).qr);
                    return;
                  }
                  if (
                    confirm(
                      "Lưu và bật nhận tiền vào " + body.account_number + "?",
                    )
                  ) {
                    await api(path, "PUT", body);
                    set(false);
                    ok("Đã cập nhật tài khoản");
                  }
                } catch (e: any) {
                  fail(e.message);
                }
              }}
            >
              <label>
                Ngân hàng
                <input
                  required
                  name="bank"
                  list="banks"
                  defaultValue={dest?.bank_name}
                />
              </label>
              <datalist id="banks">
                {banks.map(([bin, name]) => (
                  <option key={bin} value={name} />
                ))}
              </datalist>
              <label>
                Số tài khoản
                <input
                  name="account_number"
                  required
                  inputMode="numeric"
                  pattern="[0-9]{5,24}"
                  defaultValue={dest?.account_number}
                />
              </label>
              <label>
                Tên chủ tài khoản
                <input
                  name="account_name"
                  required
                  defaultValue={dest?.account_name}
                />
              </label>
              {preview && (
                <>
                  <QRCodeSVG marginSize={3} size={155} value={preview} />
                  <p>
                    QR mẫu 10.000 ₫ · Chỉ kiểm tra thông tin, không chuyển tiền.
                  </p>
                </>
              )}
              <p role="alert">{issue}</p>
              <button className="primary">
                {preview ? "Lưu thay đổi" : "Xem trước QR"}
              </button>
            </form>
          </Dialog>
        )}
      </section>
      <section>
        <h2>Phương thức thanh toán</h2>
        {rows.map((r) => (
          <div className="row method" key={r.provider}>
            <div>
              <strong>{r.display_name}</strong>
              <p>
                {!r.ready
                  ? "Chưa cấu hình"
                  : !r.is_active
                    ? "Đang tắt"
                    : r.provider === "BANK_VIETQR" || r.provider === "WALLET"
                      ? "Sẵn sàng"
                      : cfg.simulation && !r.merchant_code
                        ? "Mô phỏng"
                        : r.provider === "LINKED"
                          ? "Mô phỏng"
                          : "Sandbox"}
              </p>
            </div>
            {r.id && <button onClick={() => configure(r)}>Nâng cao</button>}
            <button
              role="switch"
              aria-label={r.display_name}
              aria-checked={r.is_active}
              disabled={!r.ready && !r.is_active}
              onClick={() =>
                api("/admin/payment-methods/" + r.provider, "PATCH", {
                  enabled: !r.is_active,
                })
                  .then(() => ok("Đã cập nhật"))
                  .catch(error)
              }
            >
              {r.is_active ? "Bật" : "Tắt"}
            </button>
          </div>
        ))}
        {advanced && (
          <Editor
            title={advanced.display_name}
            row={advanced}
            fields={
              advanced.provider === "BANK_VIETQR"
                ? "webhook_secret"
                : advanced.provider === "MOMO"
                  ? "merchant_code access_key secret_key"
                  : "merchant_code hash_secret"
            }
            close={() => configure(null)}
            save={(v) =>
              api("/admin/payment-channels/" + advanced.id, "PATCH", v)
            }
          />
        )}
      </section>
      <SepayWebhookBox
        vietqr={rows.find((r) => r.provider === "BANK_VIETQR")}
        onConfigure={(r) => configure(r)}
      />
    </>
  );
}

function SepayWebhookBox({
  vietqr,
  onConfigure,
}: {
  vietqr?: Row;
  onConfigure: (r: Row) => void;
}) {
  const [webhookUrl, setWebhookUrl] = useState<string>("");
  const [copied, setCopied] = useState(false);

  const loadInfo = () => {
    fetch("/connect-info.json", { cache: "no-store" })
      .then((r) => (r.ok ? r.json() : null))
      .then((d) => setWebhookUrl(d?.sepay_webhook_url || ""))
      .catch(() => setWebhookUrl(""));
  };

  useEffect(loadInfo, []);

  const hasSecret = Boolean(vietqr?.configured?.webhook_secret);
  const copy = () => {
    if (!webhookUrl) return;
    navigator.clipboard?.writeText(webhookUrl).then(() => {
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    });
  };

  return (
    <section>
      <div className="row">
        <h2>Tự động cộng tiền VietQR (SePay Webhook)</h2>
        <div className="flex gap-2 flex-wrap">
          {vietqr?.id && (
            <button onClick={() => onConfigure(vietqr)}>
              {hasSecret ? "Đổi API Key SePay" : "Đặt API Key SePay"}
            </button>
          )}
          <button onClick={loadInfo}>
            <RefreshCw size={15} /> Làm mới URL
          </button>
        </div>
      </div>
      <p>
        Trạng thái khóa API Key:{" "}
        <strong>{hasSecret ? "Đã cấu hình" : "Chưa đặt (bấm Đặt API Key SePay)"}</strong>
      </p>
      {webhookUrl ? (
        <div className="row">
          <code style={{ wordBreak: "break-all" }}>{webhookUrl}</code>
          <button className="primary" onClick={copy}>
            {copied ? <Check size={15} /> : <Copy size={15} />}
            {copied ? "Đã chép" : "Sao chép URL"}
          </button>
        </div>
      ) : (
        <p>
          Chưa phát hiện Cloudflare Quick Tunnel. Chạy{" "}
          <code>Start-SmartPark.cmd</code> (có Internet) để sinh URL HTTPS nhận
          webhook SePay — Tunnel chỉ mở duy nhất đường dẫn{" "}
          <code>/api/v1/payments/webhooks/</code>.
        </p>
      )}
      <p>
        Cấu hình trên <strong>my.sepay.vn → Tích hợp Webhooks</strong>: dán URL
        trên, chọn <strong>Kiểu chứng thực: API Key</strong> trùng với{" "}
        <code>Webhook secret</code> vừa đặt, sự kiện <strong>Chỉ tiền vào</strong>
        . Khi khách quét VietQR chuyển đúng số tiền và nội dung{" "}
        <code>SPK…</code>, ví sẽ tự cộng ngay sau vài giây.
      </p>
    </section>
  );
}
