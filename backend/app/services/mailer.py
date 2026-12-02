import asyncio
import logging
import smtplib
from email.message import EmailMessage

from app.core.config import settings

log = logging.getLogger("park.mail")

# Khi SMTP_HOST rỗng (môi trường test) thư được lưu ở đây thay vì gửi đi
OUTBOX: list[dict] = []


def _send_sync(to: str, subject: str, body: str) -> None:
    if not settings.SMTP_HOST:
        OUTBOX.append({"to": to, "subject": subject, "body": body})
        return
    msg = EmailMessage()
    msg["From"] = settings.MAIL_FROM
    msg["To"] = to
    msg["Subject"] = subject
    msg.set_content(body)
    with smtplib.SMTP(settings.SMTP_HOST, settings.SMTP_PORT, timeout=10) as smtp:
        smtp.send_message(msg)


async def send_email(to: str, subject: str, body: str) -> None:
    try:
        await asyncio.to_thread(_send_sync, to, subject, body)
    except Exception:
        log.warning("Gửi email thất bại tới %s", to.split("@")[-1])
