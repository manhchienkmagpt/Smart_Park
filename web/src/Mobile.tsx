import {
  useState,
  useEffect,
  useRef,
  createContext,
  useContext,
  type ReactNode,
} from "react";
import {
  FerrisWheel,
  CalendarDays,
  ArrowLeft,
  ArrowRight,
  Users,
  Flame,
  Droplets,
  Moon,
  Sun,
  Eye,
  EyeOff,
  RefreshCw,
  Ticket,
  Wallet,
  UserCircle,
  House,
  ScanLine,
} from "lucide-react";
import { QRCodeCanvas } from "qrcode.react";
import { api, login, type RecordData as Row } from "./api";
import "./mobile.css";
import { ParkMap } from "./ParkMap";

const M = createContext<Row>({});
const today = () =>
  new Date().toLocaleDateString("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" });
const money = (n: number) => Number(n).toLocaleString("vi-VN") + " ₫";
const time = (s: string) =>
  new Date(s).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" });
const states: Row = {
  ISSUED: "Chưa sử dụng",
  CHECKED_IN: "Đã vào cổng",
  TEMP_OUT: "Ra tạm",
  CHECKED_OUT: "Đã ra",
  CANCELLED: "Đã hủy",
  BOOKED: "Đã đặt",
  USED: "Đã chơi",
  CALLED: "Sẵn sàng vào chơi",
  WAITING: "Đang chờ",
  RIDDEN: "Đã chơi",
  PENDING: "Đang chờ thanh toán",
  AWAITING_CONFIRM: "Chờ OTP",
  EXPIRED: "Hết hạn",
  SUCCEEDED: "Thành công",
  REVIEW: "Chờ đối soát",
  REJECTED: "Đã từ chối",
  OPEN: "Đang mở",
  MAINTENANCE: "Bảo trì",
  CLOSED: "Đóng cửa",
};
const crowdLabels: Record<string, string> = {
  LOW: "Đang vắng",
  MEDIUM: "Vừa phải",
  HIGH: "Đang đông",
};
function useData(path: string, init: any = []) {
  const { version, error } = useContext(M);
  const [data, set] = useState<any>(init);
  useEffect(() => {
    set(init);
  }, [path]);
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
  return data;
}
function Form({
  children,
  submit,
  label,
}: {
  children: ReactNode;
  submit: (v: Row) => Promise<any>;
  label: string;
}) {
  const [valid, validate] = useState(false);
  const [busy, set] = useState(false),
    [issue, fail] = useState("");
  return (
    <form
      onInput={(e) => validate(e.currentTarget.matches(":valid"))}
      onSubmit={async (e) => {
        e.preventDefault();
        if (busy) return;
        set(true);
        fail("");
        try {
          await submit(Object.fromEntries(new FormData(e.currentTarget)));
        } catch (e: any) {
          fail(e.message);
        } finally {
          set(false);
        }
      }}
    >
      {children}
      {issue && <p role="alert">{issue}</p>}
      <button
        disabled={busy || (label === "Đăng nhập" && !valid)}
        className="primary"
      >
        {busy ? "Đang xử lý…" : label}
      </button>
    </form>
  );
}
function Auth() {
  const { set, ok } = useContext(M),
    [mode, go] = useState("login"),
    [email, save] = useState("");
  const [reveal, see] = useState(false);
  const titles: Row = {
    login: "Đăng nhập",
    register: "Đăng ký",
    "forgot-password": "Gửi mã OTP",
    "reset-password": "Đặt lại mật khẩu",
  };
  return (
    <>
      <section className="signIn">
        <img className="badgeMark" src={mark} alt="" />
        <h1>{mode === "login" ? "Chào mừng trở lại" : titles[mode]}</h1>
        {mode === "login" && <p>Đăng nhập vào tài khoản Smart Park của bạn</p>}
        <Form
          key={mode}
          label={titles[mode]}
          submit={async (v) => {
            if (mode === "login") {
              set(await login(v));
              return;
            }
            await api("/auth/" + mode, "POST", v);
            save(v.email);
            go(mode === "forgot-password" ? "reset-password" : "login");
            ok(
              mode === "forgot-password"
                ? "Kiểm tra email để lấy mã OTP"
                : "Đã lưu. Hãy đăng nhập.",
            );
          }}
        >
          {mode === "register" && (
            <label>
              Họ tên
              <input required name="full_name" />
            </label>
          )}
          <label>
            Email
            <input
              required
              type="email"
              placeholder="ban@email.com"
              name="email"
              defaultValue={email}
              autoComplete="username"
            />
          </label>
          {mode === "reset-password" && <Otp />}
          {mode !== "forgot-password" && (
            <label>
              Mật khẩu
              <div className="reveal">
                <input
                  type={reveal ? "text" : "password"}
                  placeholder="Nhập mật khẩu của bạn"
                  required
                  name={mode === "reset-password" ? "new_password" : "password"}
                  autoComplete={
                    mode === "login" ? "current-password" : "new-password"
                  }
                />
                <button
                  type="button"
                  aria-label={reveal ? "Ẩn mật khẩu" : "Hiện mật khẩu"}
                  className="textBtn"
                  onClick={() => see(!reveal)}
                >
                  {reveal ? <Eye size={20} /> : <EyeOff size={20} />}
                </button>
              </div>
            </label>
          )}
          {mode === "login" && (
            <button
              type="button"
              className="textBtn forgot"
              onClick={() => go("forgot-password")}
            >
              Quên mật khẩu?
            </button>
          )}
        </Form>
      </section>
      {mode === "login" ? (
        <button className="register" onClick={() => go("register")}>
          Chưa có tài khoản? Đăng ký
        </button>
      ) : (
        <button className="register" onClick={() => go("login")}>
          Về đăng nhập
        </button>
      )}
    </>
  );
}
const Otp = () => (
  <label>
    OTP trong email
    <input
      name="otp"
      required
      inputMode="numeric"
      pattern="[0-9]{6}"
      autoComplete="one-time-code"
    />
  </label>
);
function Profile() {
  const { user, set, ok, error } = useContext(M);
  return (
    <>
      <div className="payHero">
        <UserCircle size={44} />
        <h2>{user.full_name}</h2>
        <p>{user.email}</p>
      </div>
      <section>
        <h2>Thông tin cá nhân</h2>
        <Form
          label="Lưu hồ sơ"
          submit={async (v) => {
            set(
              await api("/users/me", "PATCH", { ...v, phone: v.phone || null }),
            );
            ok("Đã lưu hồ sơ");
          }}
        >
          <label>
            Họ tên
            <input required name="full_name" defaultValue={user.full_name} />
          </label>
          <label>
            Điện thoại
            <input name="phone" defaultValue={user.phone} />
          </label>
        </Form>
      </section>
      <section>
        <h2>Đổi mật khẩu</h2>
        <Form
          label="Đổi mật khẩu"
          submit={async (v) => {
            await api("/auth/mobile/change-password", "POST", v);
            await refreshMobile();
            ok("Đã đổi mật khẩu");
          }}
        >
          <label>
            Mật khẩu hiện tại
            <input type="password" name="current_password" required />
          </label>
          <label>
            Mật khẩu mới
            <input type="password" name="new_password" minLength={8} required />
          </label>
        </Form>
        <button
          onClick={() =>
            api("/auth/mobile/logout", "POST")
              .then(() => set(null))
              .catch(error)
          }
        >
          Đăng xuất
        </button>
      </section>
    </>
  );
}
import { refresh as refreshMobile } from "./api";
function Countdown({ until }: { until: string }) {
  const [now, set] = useState(Date.now());
  useEffect(() => {
    const t = setInterval(() => set(Date.now()), 1000);
    return () => clearInterval(t);
  }, []);
  const n = Math.max(0, Math.ceil((Date.parse(until) - now) / 1000));
  return (
    <strong>
      {n
        ? Math.floor(n / 60) + ":" + String(n % 60).padStart(2, "0")
        : "Hết hạn"}
    </strong>
  );
}
function ShowQR({ source, close }: { source: Row; close: () => void }) {
  const [qr, set] = useState<Row | null>(null),
    { error } = useContext(M);
  useEffect(() => {
    let active = true,
      t: number;
    async function issue() {
      try {
        const q = await api(
          source.path,
          source.body ? "POST" : "GET",
          source.body,
        );
        if (active) {
          set(q);
          t = window.setTimeout(
            issue,
            Math.max(1000, q.ttl_seconds * 1000 - 2000),
          );
        }
      } catch (e) {
        if (active) {
          error(e);
          close();
        }
      }
    }
    issue();
    return () => {
      active = false;
      clearTimeout(t);
    };
  }, [source]);
  return (
    <section className="code">
      <h2>Đưa mã cho nhân viên</h2>
      {qr && (
        <>
          <QRCodeCanvas value={qr.qr_token} size={288} marginSize={4} />
          <Countdown until={qr.expires_at} />
        </>
      )}
      <button onClick={close}>Đóng mã</button>
    </section>
  );
}
function Tickets() {
  const types: Row[] = useData("/ticket-types"),
    tickets: Row[] = useData("/tickets?limit=100");
  const { show, run, page, go } = useContext(M);
  const [filter, filterBy] = useState(0);
  const active = tickets.filter((t) =>
    ["ISSUED", "TEMP_OUT", "CHECKED_IN"].includes(t.status),
  );
  const lists = [tickets, active, tickets.filter((t) => !active.includes(t))];

  const [day, date] = useState(today()),
    [cart, set] = useState<Row>({}),
    [selected, pick] = useState<number[]>([]);
  const info = useData("/park/schedule?day=" + day, {});
  const items = types
    .filter((t) => cart[t.id] > 0)
    .map((t) => ({ ticket_type_id: t.id, quantity: cart[t.id] }));
  const total = types.reduce((a, t) => a + t.price * (cart[t.id] || 0), 0);
  return (
    <>
      {page === 6 ? (
        <section>
          <h2>Thanh toán tức thì qua ví nội bộ</h2>
          <label>
            Ngày tham quan
            <input
              type="date"
              value={day}
              min={today()}
              onChange={(e) => date(e.target.value)}
            />
          </label>
          <p>
            {info.is_closed
              ? "Công viên đóng cửa"
              : "Còn " + (info.available ?? "…") + " chỗ"}
          </p>
          {types.map((t) => (
            <div className="row line" key={t.id}>
              <div>
                <b>{t.name}</b>
                <p>
                  {money(t.price)} · {t.fast_pass_quota || 0} lượt VIP
                </p>
              </div>
              <input
                className="qty"
                type="number"
                aria-label={t.name}
                min="0"
                max="10"
                value={cart[t.id] ?? 0}
                onChange={(e) =>
                  set({ ...cart, [t.id]: Math.max(0, Number(e.target.value)) })
                }
              />
            </div>
          ))}
          {total > 0 && !info.is_closed && (
            <Checkout amount={total} order={{ visit_date: day, items }} />
          )}
        </section>
      ) : (
        <>
          <div className="row">
            <p>{active.length} vé khả dụng</p>
            <button onClick={() => go(6)}>Mua vé</button>
          </div>
          <div className="chips">
            {["Tất cả", "Khả dụng", "Lịch sử"].map((name, i) => (
              <button
                aria-pressed={filter === i}
                key={i}
                onClick={() => filterBy(i)}
              >
                {name} ({lists[i].length})
              </button>
            ))}
          </div>
          {selected.length > 0 && (
            <button
              className="primary"
              onClick={() =>
                show({
                  path: "/tickets/batch-qr",
                  body: { ticket_ids: selected },
                })
              }
            >
              QR nhóm · {selected.length} vé
            </button>
          )}
          {!lists[filter].length && (
            <section className="empty">
              <Ticket />
              <h2>
                {tickets.length
                  ? "Không có vé trong mục này"
                  : "Chưa có vé tham quan"}
              </h2>
              <p>
                Mua vé điện tử để qua cổng nhanh chóng chỉ với một lần quét.
              </p>
              <button className="primary" onClick={() => go(6)}>
                Mua vé ngay
              </button>
            </section>
          )}
          {lists[filter].map((t) => (
            <section key={t.id} className="ticketCard">
              <b>
                {t.ticket_type_name} · #{t.id}
              </b>
              <p>
                {t.visit_date} · {states[t.status]} · VIP{" "}
                {t.fast_pass_remaining}
              </p>
              {t.status === "CHECKED_IN" && (
                <p>Đã vào cổng · Hợp lệ chơi các trò hôm nay</p>
              )}
              {t.status === "ISSUED" && (
                <div className="row">
                  {t.visit_date === today() && (
                    <>
                      <label className="row">
                        <input
                          type="checkbox"
                          checked={selected.includes(t.id)}
                          onChange={(e) =>
                            pick(
                              e.target.checked
                                ? [...selected, t.id]
                                : selected.filter((i) => i !== t.id),
                            )
                          }
                        />
                        Nhóm
                      </label>
                      <button
                        onClick={() => show({ path: "/tickets/" + t.id + "/qr" })}
                      >
                        Mở QR vào cổng
                      </button>
                    </>
                  )}
                  <button
                    onClick={() =>
                      confirm("Hủy vé này?") &&
                      run("/tickets/" + t.id + "/cancel")
                    }
                  >
                    Hủy vé
                  </button>
                </div>
              )}
            </section>
          ))}
        </>
      )}
    </>
  );
}
function Rides() {
  const { user, go, page, target, show, run, ok, reload } = useContext(M),
    visitor = user.role === "VISITOR";
  const [query, search] = useState(typeof target === "string" ? target : ""),
    [filter, filterBy] = useState(0);
  const rides: Row[] = useData("/rides"),
    bookings: Row[] = useData(visitor && page === 7 ? "/bookings" : ""),
    queue: Row[] = useData(visitor && page === 7 ? "/queue" : ""),
    wallet: Row = useData(visitor ? "/wallet" : "", { balance: 0 });
  const [ride, set] = useState<Row | null>(
      typeof target === "object" ? target : null,
    ),
    [day, date] = useState(today()),
    [size, setSize] = useState(1),
    [vip, setVip] = useState(false),
    [slotId, setSlotId] = useState(""),
    [busy, setBusy] = useState(false),
    [issue, setIssue] = useState("");
  const slots: Row[] = useData(
    ride && ride.requires_booking
      ? "/rides/" + ride.id + "/slots?day=" + day
      : "",
  );
  const openRide = (r: Row) => {
    set(r);
    setSize(1);
    setVip(false);
    setSlotId("");
    setIssue("");
  };
  const activePasses = queue.filter((q) =>
    ["CALLED", "WAITING", "RIDDEN", "NO_SHOW"].includes(q.status),
  );
  return (
    <>
      {page === 7 ? (
        <>
          <p>
            {activePasses.length} vé lượt chơi • {bookings.length} lịch đặt
          </p>
          {!activePasses.length && !bookings.length && (
            <section className="empty">
              <CalendarDays />
              <h2>Chưa có lượt chơi</h2>
              <button onClick={() => go(2)}>Xem trò chơi</button>
            </section>
          )}
          {[...activePasses, ...bookings].map((b) => {
            const path = (b.slot_id ? "/bookings/" : "/queue/") + b.id;
            const isWalkUp = !b.slot_id && b.entry_mode === "WALK_UP";
            return (
              <section key={path}>
                <b>
                  {b.ride_name} · {states[b.status] || b.status}
                </b>
                <p>
                  {b.start_at
                    ? time(b.start_at)
                    : isWalkUp
                      ? "Vé lượt dùng trong ngày hôm nay"
                      : "Lượt chơi hôm nay"}{" "}
                  · {b.party_size} người
                </p>
                <div className="row">
                  {["BOOKED", "CALLED"].includes(b.status) && (
                    <button onClick={() => show({ path: path + "/qr" })}>
                      Mở QR
                    </button>
                  )}
                  {["BOOKED", "WAITING", "CALLED"].includes(b.status) && (
                    <button
                      onClick={() =>
                        confirm(
                          "Xác nhận hủy lượt và hoàn tiền/lượt VIP về ví?",
                        ) &&
                        run(
                          b.slot_id ? path + "/cancel" : path,
                          undefined,
                          b.slot_id ? "POST" : "DELETE",
                        )
                      }
                    >
                      Hủy lượt
                    </button>
                  )}
                </div>
              </section>
            );
          })}
        </>
      ) : (
        <>
          <div className="row">
            <p>
              {rides.filter((r) => r.status === "OPEN").length}/{rides.length}{" "}
              trò chơi đang mở cửa
            </p>
            {visitor && (
              <button className="textBtn" onClick={() => go(7)}>
                <CalendarDays size={18} /> Lượt chơi của tôi
              </button>
            )}
          </div>
          <input
            type="search"
            placeholder="Tìm trò chơi hoặc khu vực"
            value={query}
            onChange={(e) => search(e.target.value)}
          />
          <div className="chips">
            {["Tất cả", "Đang mở", "Đang vắng"].map((name, i) => (
              <button
                key={name}
                aria-pressed={filter === i}
                onClick={() => filterBy(i)}
              >
                {name}
              </button>
            ))}
          </div>
          {rides
            .filter(
              (r) =>
                (r.name + " " + r.zone)
                  .toLowerCase()
                  .includes(query.toLowerCase()) &&
                (!filter ||
                  (r.status === "OPEN" &&
                    (filter === 1 || r.crowd_level === "LOW"))),
            )
            .sort(
              (a, b) =>
                Number(b.id === target?.id) - Number(a.id === target?.id),
            )
            .map((r) => {
              const total = vip ? 0 : (r.price || 0) * size;
              const balance = Number(wallet.balance ?? 0);
              const missing = Math.max(0, total - balance);
              const openSlots = slots.filter(
                (s) => s.ride_id === r.id && s.available > 0,
              );
              const chosenSlot = slotId || String(openSlots[0]?.id || "");
              return (
                <section className="rideCard" key={r.id}>
                  <RidePhoto r={r} />
                  <h2>{r.name}</h2>
                  <p>
                    {r.zone} ·{" "}
                    {r.min_height_cm ? r.min_height_cm + " cm · " : ""}
                    {r.duration_minutes} phút
                  </p>
                  <p>
                    {r.status !== "OPEN"
                      ? states[r.status] || r.status
                      : crowdLabels[r.crowd_level] || "Đang vắng"}{" "}
                    · {r.price ? money(r.price) : "Miễn phí"}
                    {r.requires_booking ? " · Suất giờ cố định" : ""}
                  </p>
                  {visitor && r.status === "OPEN" && (
                    <>
                      {!r.requires_booking && !r.price ? (
                        <p>
                          Miễn phí cùng vé vào cổng · Vào chơi trực tiếp không
                          cần đặt chỗ hay quét mã.
                        </p>
                      ) : ride?.id === r.id ? (
                        <div>
                          <p>{r.description}</p>
                          {r.requires_booking && (
                            <>
                              <label>
                                Ngày đặt lịch
                                <input
                                  type="date"
                                  min={today()}
                                  value={day}
                                  onChange={(e) => {
                                    date(e.target.value);
                                    setSlotId("");
                                  }}
                                />
                              </label>
                              <label>
                                Khung giờ cố định
                                <select
                                  value={chosenSlot}
                                  onChange={(e) => setSlotId(e.target.value)}
                                >
                                  {!openSlots.length && (
                                    <option value="">
                                      Hết khung giờ trống ngày này
                                    </option>
                                  )}
                                  {openSlots.map((s) => (
                                    <option key={s.id} value={s.id}>
                                      {time(s.start_at)} · còn {s.available} chỗ
                                    </option>
                                  ))}
                                </select>
                              </label>
                            </>
                          )}
                          <label>
                            Số người
                            <input
                              type="number"
                              value={size}
                              min={1}
                              max={10}
                              onChange={(e) =>
                                setSize(Math.max(1, Number(e.target.value) || 1))
                              }
                            />
                          </label>
                          {r.price > 0 && (
                            <label className="row">
                              <input
                                type="checkbox"
                                checked={vip}
                                onChange={(e) => setVip(e.target.checked)}
                              />
                              Dùng lượt VIP (miễn phí phụ thu)
                            </label>
                          )}
                          <p>
                            Tổng chi phí:{" "}
                            <b>{vip ? "0 ₫ (VIP)" : money(total)}</b> · Số dư
                            ví: <b>{money(balance)}</b>
                          </p>
                          {issue && <p role="alert">{issue}</p>}
                          {missing > 0 ? (
                            <div>
                              <p role="alert">
                                Số dư ví thiếu {money(missing)}. Nạp nhanh qua
                                VietQR ngay bên dưới để hoàn tất:
                              </p>
                              <Checkout amount={Math.max(10000, missing)} />
                            </div>
                          ) : (
                            <div className="row">
                              <button
                                className="primary"
                                disabled={
                                  busy || (r.requires_booking && !chosenSlot)
                                }
                                onClick={async () => {
                                  const body = {
                                    party_size: size,
                                    use_vip_pass: vip,
                                  };
                                  if (
                                    !confirm(
                                      (vip
                                        ? "Dùng lượt VIP"
                                        : "Thanh toán " + money(total)) +
                                        " cho " +
                                        size +
                                        " khách?",
                                    )
                                  )
                                    return;
                                  setBusy(true);
                                  setIssue("");
                                  try {
                                    if (r.requires_booking) {
                                      await api("/bookings", "POST", {
                                        ...body,
                                        slot_id: Number(chosenSlot),
                                      });
                                    } else {
                                      await api(
                                        "/rides/" + r.id + "/walk-up",
                                        "POST",
                                        body,
                                      );
                                    }
                                    set(null);
                                    reload();
                                    go(7);
                                    ok(
                                      r.requires_booking
                                        ? "Đã đặt suất chơi"
                                        : "Đã mua lượt chơi · Mở QR để vào chơi",
                                    );
                                  } catch (e: any) {
                                    setIssue(e.message);
                                  } finally {
                                    setBusy(false);
                                  }
                                }}
                              >
                                {busy
                                  ? "Đang xử lý…"
                                  : r.requires_booking
                                    ? "Xác nhận đặt suất"
                                    : "Mua lượt chơi · Nhận QR"}
                              </button>
                              <button onClick={() => set(null)}>Đóng</button>
                            </div>
                          )}
                        </div>
                      ) : (
                        <button onClick={() => openRide(r)}>
                          {r.requires_booking
                            ? "Đặt khung giờ"
                            : "Mua lượt chơi"}
                        </button>
                      )}
                    </>
                  )}
                </section>
              );
            })}
        </>
      )}
    </>
  );
}

function Checkout({ order, amount }: { order?: Row; amount: number }) {
  const channels: Row[] = useData("/payments/methods"),
    links: Row[] = useData("/payments/linked-methods"),
    opts = useData("/payments/options", {});
  const { ok, pay, go } = useContext(M);
  const key = useRef(crypto.randomUUID());
  const prior = useRef("");
  return (
    <Form
      label={(order ? "Thanh toán " : "Nạp ") + money(amount)}
      submit={async (v) => {
        const payload = JSON.stringify([order, amount, v.method]);
        if (prior.current !== payload) {
          prior.current = payload;
          key.current = crypto.randomUUID();
        }
        if (v.method === "wallet") {
          await api("/tickets/purchase", "POST", order, key.current);
          key.current = crypto.randomUUID();
          ok("Mua vé thành công");
          go(1);
          return;
        }
        const linked = v.method.startsWith("link");
        const item = await api(
          "/payments/intents",
          "POST",
          {
            channel_id: linked ? channels[0].id : Number(v.method),
            linked_method_id: linked ? Number(v.method.slice(4)) : undefined,
            purpose: order ? "TICKET_ORDER" : "WALLET_TOPUP",
            order,
            amount: order ? undefined : amount,
          },
          key.current,
        );
        pay(item.id);
        ok("Đã tạo lệnh");
      }}
    >
      <label>
        Phương thức thanh toán
        <select name="method" required>
          <option value="">Chọn phương thức</option>
          {order && opts.wallet && (
            <option value="wallet">Ví Smart Park</option>
          )}
          {channels.map((c) => (
            <option value={c.id} key={c.id}>
              {c.display_name}
              {c.provider !== "BANK_VIETQR" && c.simulation_enabled
                ? " · Thử nghiệm"
                : ""}
            </option>
          ))}
          {!!channels.length &&
            opts.linked &&
            links
              .filter((l) => l.status === "ACTIVE")
              .map((l) => (
                <option key={l.id} value={"link" + l.id}>
                  {l.masked_account} · Mô phỏng
                </option>
              ))}
        </select>
      </label>
      {!channels.length && <p>Chưa có kênh nhận chuyển khoản.</p>}
    </Form>
  );
}
function Payment({ id }: { id: number }) {
  const path = "/payments/intents/" + id,
    i = useData(path, null),
    channels: Row[] = useData("/payments/methods");
  const { pay, ok, reload, error } = useContext(M);
  const ref = useRef<HTMLCanvasElement>(null);
  const [qrImg, setQrImg] = useState("");
  const pending = ["PENDING", "AWAITING_CONFIRM"].includes(i?.status);
  useEffect(() => {
    if (!pending) return;
    const t = setInterval(reload, 10000);
    return () => clearInterval(t);
  }, [pending]);
  useEffect(() => {
    if (!pending || !i?.qr_payload || !ref.current) {
      setQrImg("");
      return;
    }
    try {
      setQrImg(ref.current.toDataURL("image/png"));
    } catch {
      setQrImg("");
    }
  }, [pending, i?.qr_payload]);
  if (!i) return <button onClick={() => pay(null)}>Trở lại</button>;
  const c = channels.find((c) => c.id === i.channel_id);
  const downloadQr = () => {
    const canvas = ref.current;
    if (!canvas) return;
    canvas.toBlob((blob) => {
      if (!blob) return;
      const objUrl = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.download = `SmartPark-${i.reference_code || "QR"}.png`;
      a.href = objUrl;
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(objUrl), 2000);
      ok("Đã tải ảnh QR");
    }, "image/png");
  };
  return (
    <section className="code">
      <h2>
        {money(i.amount)} · {states[i.status] || i.status}
      </h2>
      {i.simulated && <strong>Mô phỏng · Không chuyển tiền thật</strong>}
      {pending && (
        <>
          <p>
            Thời gian còn lại <Countdown until={i.expires_at} />
          </p>
          {i.qr_payload && (
            <>
              <QRCodeCanvas
                ref={ref}
                size={512}
                marginSize={4}
                value={i.qr_payload}
                style={{ display: qrImg ? "none" : "block", width: 288, height: 288 }}
              />
              {qrImg && (
                <img
                  src={qrImg}
                  alt="Mã QR thanh toán Smart Park"
                  width={288}
                  height={288}
                  style={{
                    width: 288,
                    height: 288,
                    borderRadius: 12,
                    background: "#ffffff",
                  }}
                />
              )}
              <button type="button" onClick={downloadQr}>
                Tải ảnh QR
              </button>
              <small style={{ opacity: 0.8 }}>
                Trên iPhone: nhấn giữ trực tiếp vào mã QR rồi chọn{" "}
                <strong>Lưu vào Ảnh</strong> để lưu thẳng vào thư viện.
              </small>
            </>
          )}
          {i.checkout_url && (
            <a href={i.checkout_url} target="_blank" rel="noreferrer">
              Mở cổng thanh toán Sandbox
            </a>
          )}
          {i.method === "VIETQR" && c && (
            <>
              <b>
                {c.bank_name} · {c.account_name}
              </b>
              <button
                onClick={() =>
                  navigator.clipboard
                    .writeText(c.account_number)
                    .then(() => ok("Đã sao chép"))
                    .catch(error)
                }
              >
                Sao chép {c.account_number}
              </button>
            </>
          )}
          {i.status === "AWAITING_CONFIRM" && (
            <Form
              label="Xác nhận OTP"
              submit={async (v) => {
                await api(path + "/confirm-linked", "POST", v);
                ok("Đã xác nhận");
              }}
            >
              <Otp />
            </Form>
          )}
        </>
      )}
      <button
        onClick={() =>
          navigator.clipboard
            .writeText(i.reference_code)
            .then(() => ok("Đã sao chép"))
            .catch(error)
        }
      >
        Nội dung · {i.reference_code}
      </button>
      <button onClick={() => pay(null)}>Quay lại</button>
    </section>
  );
}
function Funds() {
  const [amount, set] = useState(100000),
    [filter, filterBy] = useState("");
  const balance = useData("/wallet", {}),
    opts = useData("/payments/options", {}),
    links: Row[] = useData("/payments/linked-methods"),
    history: Row[] = useData("/wallet/transactions"),
    intents: Row[] = useData("/payments/intents");
  const { pay, run, ok } = useContext(M);
  return (
    <>
      <p>Chi tiêu nhanh gọn trong công viên</p>
      <div className="payHero">
        <div className="row">
          <small>SỐ DƯ HIỆN CÓ</small>
          <small>Smart Park Pay</small>
        </div>
        <h1>{money(balance.balance ?? 0)}</h1>
        <p>Dùng để mua vé tham quan, đặt trò chơi và nhận tiền hoàn tự động</p>
      </div>
      <section>
        <h2>Nạp thêm tiền vào ví</h2>
        <div className="chips">
          {[50000, 100000, 200000, 500000].map((n) => (
            <button key={n} aria-pressed={amount === n} onClick={() => set(n)}>
              +{money(n)}
            </button>
          ))}
        </div>
        <label>
          Số tiền
          <input
            type="number"
            min="10000"
            max="10000000"
            value={amount}
            onChange={(e) => set(Number(e.target.value))}
          />
        </label>
        <Checkout amount={amount} />
      </section>
      {(opts.linked || links.length > 0) && (
        <section>
          <h2>Liên kết · Mô phỏng</h2>
          {links.map((l) => {
            const path = "/payments/linked-methods/" + l.id;
            return (
              <div key={l.id}>
                <b>
                  {l.provider_name} · {l.masked_account}
                </b>
                {l.status !== "ACTIVE" ? (
                  <Form
                    label="Xác minh"
                    submit={async (v) => {
                      await api(path + "/verify", "POST", v);
                      ok("Đã xác minh");
                    }}
                  >
                    <Otp />
                  </Form>
                ) : l.is_default ? (
                  <p>Mặc định</p>
                ) : (
                  <button onClick={() => run(path, undefined, "PATCH")}>
                    Đặt mặc định
                  </button>
                )}
                <button
                  onClick={() =>
                    confirm("Gỡ liên kết " + l.masked_account + "?") &&
                    run(path, undefined, "DELETE")
                  }
                >
                  Gỡ liên kết
                </button>
              </div>
            );
          })}
          {opts.linked && (
            <Form
              label="Gửi OTP liên kết"
              submit={async (v) => {
                await api("/payments/linked-methods", "POST", {
                  provider: v.bank === "MOMO" ? "MOMO" : "BANK",
                  bank_bin: v.bank === "MOMO" ? undefined : v.bank,
                  account_number: v.account_number,
                });
                ok("Kiểm tra OTP trong email");
              }}
            >
              <label>
                Ngân hàng hoặc ví
                <select name="bank">
                  <option>MOMO</option>
                  {Object.keys(opts.banks).map((b) => (
                    <option value={b} key={b}>
                      {opts.banks[b]}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Số tài khoản / điện thoại
                <input name="account_number" inputMode="numeric" required />
              </label>
            </Form>
          )}
        </section>
      )}
      <section>
        <h2>Lệnh thanh toán</h2>
        {intents.map((i) => (
          <button key={i.id} onClick={() => pay(i.id)}>
            #{i.id} · {money(i.amount)} · {states[i.status] || i.status}
          </button>
        ))}
      </section>
      <section>
        <h2>Lịch sử giao dịch</h2>
        <div className="chips">
          {[
            ["", "Tất cả"],
            ["TOPUP", "Nạp tiền"],
            ["PAYMENT", "Chi tiêu"],
            ["REFUND", "Hoàn tiền"],
          ].map(([id, title]) => (
            <button
              key={id}
              aria-pressed={filter === id}
              onClick={() => filterBy(id)}
            >
              {title}
            </button>
          ))}
        </div>
        {!history.length && <p>Chưa có giao dịch nào</p>}
        {history
          .filter((t) => !filter || t.type === filter)
          .map((t) => (
            <div className="line" key={t.id}>
              <b>{money(t.amount)}</b>
              <p>
                {t.description} · {time(t.created_at)}
              </p>
            </div>
          ))}
      </section>
    </>
  );
}
function Scanner() {
  const { user, reload, ok } = useContext(M);
  const admin = user.role === "ADMIN",
    ride = user.assigned_station_type === "RIDE";
  const rides: Row[] = useData(admin || ride ? "/rides" : "");
  const [action, set] = useState(ride ? "RIDE" : "CHECK_IN"),
    [rid, choose] = useState(user.assigned_ride_id),
    [on, start] = useState(false),
    [msg, note] = useState("");
  const currentRide = rides.find((r) => String(r.id) === String(rid));
  const video = useRef<HTMLVideoElement>(null);
  useEffect(() => {
    if (!on) return;
    let stop = false,
      camera: MediaStream | undefined,
      t: number;
    const canvas = document.createElement("canvas"),
      ctx = canvas.getContext("2d", { willReadFrequently: true })!;
    async function scan() {
      try {
        const { default: decode } = await import("jsqr");
        if (stop) return;
        camera = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: { ideal: "environment" } },
          audio: false,
        });
        if (stop) {
          camera.getTracks().forEach((x) => x.stop());
          return;
        }
        const v = video.current!;
        v.srcObject = camera;
        await v.play();
        async function frame() {
          if (stop) return;
          if (v.videoWidth) {
            canvas.width = Math.min(v.videoWidth, 800);
            canvas.height = (canvas.width * v.videoHeight) / v.videoWidth;
            ctx.drawImage(v, 0, 0, canvas.width, canvas.height);
            const code = decode(
              ctx.getImageData(0, 0, canvas.width, canvas.height).data,
              canvas.width,
              canvas.height,
            );
            if (code) {
              start(false);
              note("Đang kiểm tra…");
              try {
                const r = await api("/staff/scan", "POST", {
                  action,
                  ride_id: action === "RIDE" ? Number(rid) : undefined,
                  qr_token: code.data,
                });
                note(r.message + " " + (r.holder_name || ""));
                reload();
              } catch (e: any) {
                note(e.message);
              }
              return;
            }
          }
          t = window.setTimeout(frame, 180);
        }
        await frame();
      } catch {
        if (!stop) {
          note("Kiểm tra quyền camera và chứng chỉ HTTPS.");
          start(false);
        }
      }
    }
    scan();
    return () => {
      stop = true;
      clearTimeout(t);
      camera?.getTracks().forEach((x) => x.stop());
    };
  }, [on]);
  return (
    <section>
      <h2>Máy quét QR</h2>
      <select
        value={action}
        disabled={on || ride || !admin}
        onChange={(e) => set(e.target.value)}
      >
        {!ride && <option value="CHECK_IN">Vào cổng (1 lần)</option>}
        {(admin || ride) && <option value="RIDE">Trò chơi</option>}
      </select>
      {admin && action === "RIDE" && (
        <select
          disabled={on}
          value={rid || ""}
          onChange={(e) => choose(e.target.value)}
        >
          <option value="">Chọn trò chơi</option>
          {rides.map((r) => (
            <option key={r.id} value={r.id}>
              {r.name}
            </option>
          ))}
        </select>
      )}
      {action === "RIDE" && rid && (
        <div>
          <p>
            Trạng thái khách hiện tại:{" "}
            <b>
              {crowdLabels[currentRide?.crowd_level] || "Đang vắng"}
            </b>
          </p>
          <div className="chips">
            {(["LOW", "MEDIUM", "HIGH"] as const).map((lvl) => (
              <button
                key={lvl}
                aria-pressed={currentRide?.crowd_level === lvl}
                onClick={async () => {
                  try {
                    await api("/staff/rides/" + rid + "/crowd-level", "PATCH", {
                      crowd_level: lvl,
                    });
                    reload();
                    ok("Đã cập nhật: " + crowdLabels[lvl]);
                  } catch (e: any) {
                    note(e.message);
                  }
                }}
              >
                {crowdLabels[lvl]}
              </button>
            ))}
          </div>
        </div>
      )}
      {on && <video ref={video} muted playsInline />}
      <strong aria-live="polite">{msg}</strong>
      <button
        disabled={action === "RIDE" && !rid}
        className="primary"
        onClick={() => {
          note("");
          start(!on);
        }}
      >
        <ScanLine />
        {on ? "Dừng camera" : "Quét QR"}
      </button>
    </section>
  );
}
// Port of the project's Android HomeScreen and SmartParkBrand.
const mark = "/app/park/ic_smart_park_mark.png";
const cover = "/app/park/img_park_hero.jpg";
const photos: [RegExp, string][] = [
  [/tàu lượn|siêu tốc|coaster/i, "rollercoaster"],
  [/đu quay|khổng lồ|ferris/i, "ferriswheel"],
  [/tháp rơi/i, "droptower"],
  [/đĩa bay/i, "disk"],
  [/trượt nước/i, "slide"],
  [/vượt sóng/i, "rapids"],
  [/tàu hỏa/i, "train"],
  [/mê cung/i, "mirrors"],
  [/5d/i, "cinema"],
  [/khinh khí/i, "balloon"],
  [/trên không/i, "swings"],
  [/thác nước|vượt thác/i, "waterfall"],
  [/nhà ma|bí ẩn|ám/i, "hauntedhouse"],
  [/xe điện|xe đụng|bumper/i, "bumpercar"],
  [/ngựa gỗ|vòng quay|carousel/i, "carousel"],
];
function RidePhoto({ r }: { r: Row }) {
  const image = photos.find(([pattern]) => pattern.test(r.name));
  return (
    <div className="ridePhoto">
      <img
        loading="lazy"
        alt=""
        src={
          r.image_url ||
          (image ? "/app/park/img_ride_" + image[1] + ".jpg" : cover)
        }
        onError={(e) => {
          const fallback = image
            ? "/app/park/img_ride_" + image[1] + ".jpg"
            : cover;
          if (!e.currentTarget.src.endsWith(fallback))
            e.currentTarget.src = fallback;
        }}
      />
      <span>{states[r.status] || r.status}</span>
      <b>{r.price ? money(r.price) : "Miễn phí"}</b>
    </div>
  );
}
function Landing() {
  const { user, go } = useContext(M),
    visitor = user.role === "VISITOR",
    station = user.assigned_station_type;
  const rides: Row[] = useData("/rides"),
    schedule = useData("/park/schedule", {}),
    wallet = useData(visitor ? "/wallet" : "", {}),
    types: Row[] = useData(visitor ? "/ticket-types" : ""),
    tickets: Row[] = useData(visitor ? "/tickets?limit=100" : "");
  const active = tickets.filter(
    (t) =>
      t.visit_date === today() &&
      ["ISSUED", "CHECKED_IN", "TEMP_OUT"].includes(t.status),
  ).length;
  const rail = useRef<HTMLDivElement>(null);
  const actions = visitor
    ? ([
        [6, "Mua vé", Ticket],
        [7, "Lượt chơi", CalendarDays],
        [2, "Trò chơi", FerrisWheel],
        [3, "Ví Smart", Wallet],
      ] as const)
    : ([
        [2, "Trò chơi", FerrisWheel],
        [5, station === "RIDE" ? "Điều phối" : "Quét QR", ScanLine],
      ] as const);
  if (!visitor && !["RIDE", "GATE"].includes(station))
    return (
      <section>
        <h1>Smart Park</h1>
        {user.role === "STAFF" && !station ? (
          <p>Liên hệ quản trị viên để nhận chốt trực.</p>
        ) : (
          <p>
            Đăng nhập <a href="/">Web Portal</a> để vận hành.
          </p>
        )}
        {user.role === "ADMIN" && (
          <button className="primary" onClick={() => go(5)}>
            Mở máy soát vé nhanh
          </button>
        )}
        {station === "COUNTER" && (
          <button onClick={() => go(5)}>Quầy giao dịch</button>
        )}
      </section>
    );
  return (
    <div className="landing">
      <div className="parkHero">
        <div className="row">
          <span className="hours">
            <i
              style={{ background: schedule.is_closed ? "#f87171" : "#34d399" }}
            />
            {schedule.is_closed
              ? "Hôm nay tạm nghỉ bảo trì"
              : schedule.open_time
                ? "Đang mở cửa • " +
                  schedule.open_time.slice(0, 5) +
                  " – " +
                  schedule.close_time.slice(0, 5)
                : "Đang tải giờ mở cửa…"}
          </span>
          <img className="pin" src={mark} alt="" />
        </div>
        <b>Xin chào {user.full_name},</b>
        <h1>Một chạm mở trọn ngày vui tại Smart Park</h1>
        <p>
          Đặt vé điện tử tức thì, xem tình trạng đông/vắng trực tiếp và đặt suất
          chiếu hoặc mua thêm lượt chơi chỉ với một chạm.
        </p>
        <div className="heroActions">
          <button onClick={() => go(visitor ? (active ? 1 : 6) : 5)}>
            {visitor
              ? active
                ? "Mở vé vào cổng (" + active + ")"
                : "Đặt vé ngay"
              : station === "RIDE"
                ? "Điều phối"
                : "Bật máy soát vé"}
          </button>
          <button onClick={() => go(visitor ? 8 : 2)}>
            {visitor ? "Bản đồ" : "Xem trò chơi"}
          </button>
        </div>
        <div className="row glass">
          <div>
            Trò chơi mở
            <strong>
              {rides.filter((r) => r.status === "OPEN").length}/{rides.length}{" "}
              hoạt động
            </strong>
          </div>
          <div>
            {visitor ? "Số dư ví" : "Hôm nay"}
            <strong>{visitor ? money(wallet.balance ?? 0) : today()}</strong>
          </div>
        </div>
      </div>
      <div className="quick">
        {actions.map(([id, title, Icon]) => (
          <button key={id} onClick={() => go(id)}>
            <Icon />
            {title}
          </button>
        ))}
      </div>
      {!!rides.length && (
        <div>
          <div className="row">
            <h2>Trò chơi nổi bật</h2>
            <div className="row">
              {[-1, 1].map((n) => (
                <button
                  key={n}
                  aria-label={n < 0 ? "Trước" : "Tiếp"}
                  onClick={() =>
                    rail.current?.scrollBy({
                      left:
                        n *
                        ((rail.current.firstElementChild?.clientWidth || 280) +
                          14),
                      behavior: "smooth",
                    })
                  }
                >
                  {n === -1 ? (
                    <ArrowLeft size={18} />
                  ) : (
                    <ArrowRight size={18} />
                  )}
                </button>
              ))}
              <button className="textBtn" onClick={() => go(2)}>
                Tất cả
              </button>
            </div>
          </div>
          <p>Vuốt ngang để khám phá &amp; đặt lượt nhanh</p>
          <div className="rail" ref={rail}>
            {rides.map((r) => (
              <button className="snap" key={r.id} onClick={() => go(2, r)}>
                <RidePhoto r={r} />
                <strong>{r.name}</strong>
                <span>
                  {r.status !== "OPEN"
                    ? "Tạm nghỉ"
                    : (crowdLabels[r.crowd_level] || "Đang vắng") +
                      " • " +
                      (r.price ? money(r.price) : "Miễn phí")}
                </span>
                <p>{r.description}</p>
                <p>
                  {r.zone} • {r.duration_minutes} phút
                </p>
              </button>
            ))}
          </div>
        </div>
      )}
      <div>
        <h2>Khám phá các vùng chủ đề</h2>
        <div className="zones">
          {[
            ["Phiêu lưu", "Tốc độ cao & vòng xoắn nghẹt thở", Flame],
            ["Nước", "Vượt thác mát lạnh sảng khoái", Droplets],
            ["Gia đình", "Vui nhộn cho mọi lứa tuổi", Users],
            ["Bí ẩn", "Hành trình kỳ bí đầy bất ngờ", Moon],
            ["Trung tâm", "Ngắm toàn cảnh từ trên cao", FerrisWheel],
          ].map(([name, desc, Icon]: any) => (
            <button key={name} onClick={() => go(2, "Vùng " + name)}>
              <Icon />
              <b>Vùng {name}</b>
              <p>{desc}</p>
              <small>
                {rides.filter((r) => r.zone.includes(name)).length} trò
              </small>
            </button>
          ))}
        </div>
      </div>
      <div>
        <h2>3 bước vui chơi thảnh thơi</h2>
        {[
          "Chọn vé trong vài giây",
          "Chạm mã qua cổng nhanh",
          "Lấy số chờ trò chơi từ xa",
        ].map((t, i) => (
          <div className="line" key={t}>
            <b>
              0{i + 1}　{t}
            </b>
          </div>
        ))}
      </div>
      {visitor && (
        <div>
          <div className="row">
            <h2>Hạng vé tham quan</h2>
            <button className="textBtn" onClick={() => go(6)}>
              Đặt vé
            </button>
          </div>
          {types.map((t) => (
            <div className="line" key={t.id}>
              <div className="row">
                <b>{t.name}</b>
                <strong>{money(t.price)}</strong>
              </div>
              <p>{t.description}</p>
            </div>
          ))}
        </div>
      )}
      <div className="payHero">
        <h2>
          {visitor
            ? "Sẵn sàng cho chuyến phiêu lưu đáng nhớ tại Smart Park?"
            : "Sẵn sàng đón khách tại cổng và các khu trò chơi"}
        </h2>
        <button onClick={() => go(visitor ? 6 : 5)}>
          {visitor ? "Mua vé tham quan ngay" : "Mở máy soát vé"}
        </button>
      </div>
    </div>
  );
}
function Body({ board }: { board: ReactNode }) {
  const { user, go, page, payment, pay, source, show, version } = useContext(M);
  const visitor = user.role === "VISITOR",
    staff = user.role === "STAFF",
    admin = user.role === "ADMIN",
    station = user.assigned_station_type;
  const tabs = [
    [0, "Trang chủ", House],
    [
      5,
      station === "RIDE"
        ? "Vận hành"
        : station === "COUNTER"
          ? "Quầy"
          : "Quét QR",
      ScanLine,
    ],
    [2, "Trò chơi", FerrisWheel],
    [1, "Vé của tôi", Ticket],
    [3, "Ví", Wallet],
    [4, "Tài khoản", UserCircle],
  ] as const;
  return (
    <>
      {source ? (
        <ShowQR source={source} close={() => show(null)} />
      ) : payment ? (
        <Payment id={payment} />
      ) : page === 8 && visitor ? (
        <ParkMap version={version} book={(r) => go(2, r)} />
      ) : page === 4 ? (
        <Profile />
      ) : page === 1 || page === 6 ? (
        <Tickets />
      ) : page === 2 || page === 7 ? (
        <Rides />
      ) : page === 3 ? (
        <Funds />
      ) : page === 5 ? (
        <>
          {board}
          {(admin || station === "GATE" || station === "RIDE") && <Scanner />}
        </>
      ) : (
        <Landing />
      )}
      {page !== 8 && (
        <footer>
          {tabs
            .filter(
              ([n]) =>
                n === 0 ||
                n === 4 ||
                (n === 5 && (admin || (staff && station))) ||
                (n === 2 && !admin) ||
                (visitor && [1, 3].includes(n)),
            )
            .map(([n, title, Icon]) => (
              <button
                key={n}
                aria-current={(page === 6 ? 1 : page === 7 ? 2 : page) === n}
                onClick={() => go(n)}
              >
                <span>
                  <Icon size={22} />
                </span>
                {title}
              </button>
            ))}
        </footer>
      )}
    </>
  );
}
function Session(props: Row) {
  const [page, navigate] = useState(0),
    [target, choose] = useState<Row | string | null>(null),
    [night, toggle] = useState(
      () => localStorage.getItem("park.theme") === "dark",
    ),
    [source, show] = useState(null),
    [payment, pay] = useState(null);
  function go(n: number, item: Row | string | null = null) {
    pay(null);
    show(null);
    choose(item);
    navigate(n);
    window.scrollTo(0, 0);
  }
  useEffect(() => {
    localStorage.setItem("park.theme", night ? "dark" : "light");
    document.documentElement.dataset.park = night ? "dark" : "light";
    document
      .querySelector("meta[name=theme-color]")
      ?.setAttribute("content", night ? "#090d1a" : "#f4fafd");
  }, [night]);
  const lock = useRef(false);
  async function run(path: string, body?: Row, method = "POST") {
    if (lock.current) return;
    lock.current = true;
    try {
      await api(path, method, body);
      props.ok("Đã cập nhật");
    } catch (e) {
      props.error(e);
    } finally {
      lock.current = false;
    }
  }
  useEffect(() => {
    const resume = () => {
      if (!document.hidden) {
        show(null);
        props.reload();
      }
    };
    document.addEventListener("visibilitychange", resume);
    return () => document.removeEventListener("visibilitychange", resume);
  }, []);
  return (
    <M.Provider
      value={{ ...props, page, go, target, source, show, run, payment, pay }}
    >
      <div className="phone">
        <div className="brand">
          {props.user && page !== 0 ? (
            <>
              <button
                className="textBtn"
                aria-label="Trở lại"
                onClick={() =>
                  source
                    ? show(null)
                    : payment
                      ? pay(null)
                      : go(page === 6 ? 1 : page === 7 ? 2 : 0)
                }
              >
                <ArrowLeft />
              </button>
              <b>
                {source
                  ? "Đưa mã cho nhân viên"
                  : payment
                    ? "Thanh toán"
                    : [
                        "",
                        "Vé của tôi",
                        "Trò chơi",
                        "Ví của tôi",
                        "Tài khoản",
                        props.user.assigned_station_type === "RIDE"
                          ? "Vận hành"
                          : props.user.assigned_station_type === "COUNTER"
                            ? "Quầy giao dịch"
                            : "Quét QR",
                        "Mua vé tham quan",
                        "Lượt chơi của tôi",
                        "Bản đồ công viên",
                      ][page]}
              </b>
              <button
                className="textBtn"
                aria-label="Làm mới"
                onClick={props.reload}
              >
                <RefreshCw size={20} />
              </button>
            </>
          ) : (
            <>
              <div>
                <div className="wordmark">
                  <img className="pin" src={mark} alt="" />
                  <span>Smart</span> Park
                </div>
                {props.user && <p>Khám phá công viên giải trí thông minh</p>}
              </div>
              <button
                role="switch"
                aria-label="Giao diện tối"
                aria-checked={night}
                className="sky"
                onClick={() => toggle(!night)}
              >
                {night ? <Moon /> : <Sun />}
              </button>
            </>
          )}
          {props.user && (
            <span className="sr-only">
              {props.live ? "Trực tuyến" : "Đang kết nối"}
            </span>
          )}
        </div>
        {props.message && <div role="status">{props.message}</div>}
        {props.user ? <Body board={props.board} /> : <Auth />}
      </div>
    </M.Provider>
  );
}
export function Mobile(props: Row) {
  useEffect(() => {
    document.title = "Smart Park";
    if ("serviceWorker" in navigator)
      navigator.serviceWorker.register("/app/sw.js").catch(() => {});
  }, []);
  return <Session key={props.user?.id || "guest"} {...props} />;
}
