"""Zero-dependency valid PDF 1.4 generator for Branded GST Delivery Receipts & Challans."""
from typing import Any, Dict, List


def _pdf_escape(text: str) -> str:
    ascii_safe = "".join(ch if 32 <= ord(ch) <= 126 else " " for ch in str(text or ""))
    return ascii_safe.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")


def build_gst_receipt_pdf(receipt: Dict[str, Any], tenant: Dict[str, Any]) -> bytes:
    """
    Generates a clean, printable A4 GST-style Delivery Receipt & Challan PDF (PDF 1.4).
    Uses built-in Type1 Helvetica/Helvetica-Bold fonts so it works with zero external packages.
    """
    company = tenant.get("company_name") or "DeliverEx Wholesale Pvt Ltd"
    gstin = tenant.get("gstin") or "07AABCD1234F1Z5"
    city = tenant.get("city") or "India"
    upi_vpa = tenant.get("upi_vpa") or "deliverex.ops@icici"

    rcpt_id = receipt.get("receipt_id") or "RCPT-DEMO"
    created_at = receipt.get("created_at") or ""
    customer_name = receipt.get("customer_name") or "Customer"
    invoice_id = receipt.get("invoice_id") or "INV"
    driver_name = receipt.get("driver_name") or "Raju Kumar"
    delivered = int(receipt.get("delivered_qty") or 0)
    damaged = int(receipt.get("damaged_qty") or 0)
    cash = int(receipt.get("cash_received") or 0)
    discount = int(receipt.get("discount_approved") or 0)
    balance = int(receipt.get("balance_remaining") or 0)
    channel = receipt.get("channel") or "DELIVEREX_LIVE"

    ops: List[str] = []

    def rect(x: float, y: float, w: float, h: float, r: float, g: float, b: float) -> None:
        ops.append(f"{r:.3f} {g:.3f} {b:.3f} rg {x:.1f} {y:.1f} {w:.1f} {h:.1f} re f")

    def line(x1: float, y1: float, x2: float, y2: float) -> None:
        ops.append(f"0.82 0.85 0.90 RG 0.8 w {x1:.1f} {y1:.1f} m {x2:.1f} {y2:.1f} l S")

    def txt(x: float, y: float, size: int, content: str, bold: bool = False, rgb=(0.08, 0.12, 0.20)) -> None:
        font = "/F2" if bold else "/F1"
        r, g, b = rgb
        ops.append(f"BT {r:.3f} {g:.3f} {b:.3f} rg {font} {size} Tf {x:.1f} {y:.1f} Td ({_pdf_escape(content)}) Tj ET")

    # Dark brand header banner
    rect(36, 735, 523, 76, 0.06, 0.09, 0.16)
    txt(52, 782, 18, company, bold=True, rgb=(0.98, 0.78, 0.24))
    txt(52, 762, 10, f"GSTIN: {gstin}   |   {city}   |   UPI: {upi_vpa}", rgb=(0.86, 0.90, 0.96))
    txt(52, 745, 9, "OFFICIAL DELIVERY CHALLAN & CASH SETTLEMENT RECEIPT", bold=True, rgb=(0.38, 0.92, 0.72))

    # Receipt Meta Box
    rect(36, 650, 523, 72, 0.96, 0.97, 0.99)
    txt(52, 702, 11, f"Receipt No: {rcpt_id}", bold=True)
    txt(330, 702, 10, f"Date/Time: {created_at}")
    txt(52, 682, 11, f"Customer / Shop: {customer_name}", bold=True)
    txt(330, 682, 10, f"Invoice Ref: {invoice_id}")
    txt(52, 663, 10, f"Field Driver: {driver_name}")
    txt(330, 663, 10, f"Channel: {channel}")

    # Line items header
    rect(36, 608, 523, 26, 0.12, 0.18, 0.28)
    txt(52, 617, 10, "DESCRIPTION", bold=True, rgb=(1, 1, 1))
    txt(380, 617, 10, "QUANTITY / AMOUNT", bold=True, rgb=(1, 1, 1))

    rows = [
        ("Intact Bags Delivered (Verified on Site)", f"{delivered} bags"),
        ("Damaged / Torn Bags (Moved to Quarantine)", f"{damaged} bags"),
        ("Cash Collected by Field Driver", f"Rs {cash:,}"),
        ("Approved Spot Discount (SOP Grounded)", f"Rs {discount:,}"),
        ("Remaining Invoice Balance Due", f"Rs {balance:,}"),
    ]
    y = 582
    for label, val in rows:
        txt(52, y, 11, label)
        txt(380, y, 11, val, bold=True)
        line(36, y - 10, 559, y - 10)
        y -= 32

    # Summary Highlight Box
    rect(36, 370, 523, 46, 0.92, 0.99, 0.95)
    txt(52, 396, 12, f"TOTAL SETTLED (Cash + Discount): Rs {cash + discount:,}", bold=True, rgb=(0.04, 0.45, 0.28))
    txt(52, 379, 9, f"For instant UPI balance settlement, scan or pay to {upi_vpa} quoting {invoice_id}.", rgb=(0.15, 0.28, 0.22))

    # Footer / Audit note
    line(36, 110, 559, 110)
    txt(52, 92, 9, "Computer-generated receipt synced via DeliverEx Live / Raju Bhai AI Field Ops.", rgb=(0.35, 0.40, 0.48))
    txt(52, 76, 8, "Tamper-evident hash-chained audit trail recorded in TallyPrime / ERP Ledger.", rgb=(0.45, 0.50, 0.58))

    stream_bytes = "\n".join(ops).encode("latin-1", errors="replace")

    objects = [
        b"1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n",
        b"2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n",
        b"3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >> endobj\n",
        b"4 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n",
        b"5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >> endobj\n",
        f"6 0 obj << /Length {len(stream_bytes)} >> stream\n".encode("ascii") + stream_bytes + b"\nendstream endobj\n",
    ]

    pdf = bytearray(b"%PDF-1.4\n")
    offsets = [0]
    for obj in objects:
        offsets.append(len(pdf))
        pdf.extend(obj)

    xref_pos = len(pdf)
    pdf.extend(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode("ascii"))
    for off in offsets[1:]:
        pdf.extend(f"{off:010d} 00000 n \n".encode("ascii"))
    pdf.extend(
        f"trailer << /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref_pos}\n%%EOF\n".encode("ascii")
    )
    return bytes(pdf)


def _assemble_multipage_pdf(page_streams: List[bytes]) -> bytes:
    """Builds a valid multi-page A4 PDF 1.4 with Helvetica (F1) and Helvetica-Bold (F2)."""
    if not page_streams:
        page_streams = [b""]
    # Object numbering:
    # 1 = Catalog, 2 = Pages, 3 = F1 (Helvetica), 4 = F2 (Helvetica-Bold)
    # For each page i: page_obj = 5 + i*2, content_obj = 6 + i*2
    kids_refs = " ".join(f"{5 + i * 2} 0 R" for i in range(len(page_streams)))
    objects: List[bytes] = [
        b"1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n",
        f"2 0 obj << /Type /Pages /Kids [{kids_refs}] /Count {len(page_streams)} >> endobj\n".encode("ascii"),
        b"3 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n",
        b"4 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >> endobj\n",
    ]
    for i, stream_bytes in enumerate(page_streams):
        p_id = 5 + i * 2
        c_id = 6 + i * 2
        objects.append(
            f"{p_id} 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
            f"/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents {c_id} 0 R >> endobj\n".encode("ascii")
        )
        objects.append(
            f"{c_id} 0 obj << /Length {len(stream_bytes)} >> stream\n".encode("ascii")
            + stream_bytes
            + b"\nendstream endobj\n"
        )

    pdf = bytearray(b"%PDF-1.4\n")
    offsets = [0]
    for obj in objects:
        offsets.append(len(pdf))
        pdf.extend(obj)

    xref_pos = len(pdf)
    pdf.extend(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode("ascii"))
    for off in offsets[1:]:
        pdf.extend(f"{off:010d} 00000 n \n".encode("ascii"))
    pdf.extend(
        f"trailer << /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref_pos}\n%%EOF\n".encode("ascii")
    )
    return bytes(pdf)


def build_ledger_statement_pdf(
    entries: List[Dict[str, Any]],
    customers: List[Dict[str, Any]],
    tenant: Dict[str, Any],
    generated_at: str = "",
) -> bytes:
    """
    Generates a clean, human-readable A4 Ledger Statement PDF containing:
    - Company header, GSTIN & summary KPIs (Cash Collected, Discounts, Bags, Market Balance Due)
    - Formatted table of every delivery entry (Date, Shop/Invoice, Driver, Bags, Cash, Discount, Status)
    - Party-wise Outstanding Balance Summary table
    """
    company = tenant.get("company_name") or "DeliverEx Wholesale Pvt Ltd"
    gstin = tenant.get("gstin") or "07AABCD1234F1Z5"
    city = tenant.get("city") or "India"
    upi_vpa = tenant.get("upi_vpa") or "deliverex.ops@icici"

    total_cash = sum(int(e.get("cash_received") or 0) for e in entries if "REJECTED" not in str(e.get("tally_status") or ""))
    total_disc = sum(int(e.get("discount_amount") or 0) for e in entries if "REJECTED" not in str(e.get("tally_status") or ""))
    total_ok = sum(int(e.get("delivered_qty") or 0) for e in entries)
    total_dmg = sum(int(e.get("damaged_qty") or 0) for e in entries)
    total_due = sum(int(c.get("balance_due") or 0) for c in customers)

    pages: List[List[str]] = []
    ops: List[str] = []

    def rect(x: float, y: float, w: float, h: float, r: float, g: float, b: float) -> None:
        ops.append(f"{r:.3f} {g:.3f} {b:.3f} rg {x:.1f} {y:.1f} {w:.1f} {h:.1f} re f")

    def line(x1: float, y1: float, x2: float, y2: float) -> None:
        ops.append(f"0.84 0.87 0.92 RG 0.6 w {x1:.1f} {y1:.1f} m {x2:.1f} {y2:.1f} l S")

    def txt(x: float, y: float, size: int, content: str, bold: bool = False, rgb=(0.08, 0.12, 0.20)) -> None:
        font = "/F2" if bold else "/F1"
        r, g, b = rgb
        ops.append(f"BT {r:.3f} {g:.3f} {b:.3f} rg {font} {size} Tf {x:.1f} {y:.1f} Td ({_pdf_escape(content)}) Tj ET")

    def clip_str(val: Any, limit: int) -> str:
        s = str(val or "").strip()
        return s if len(s) <= limit else s[: max(1, limit - 2)] + ".."

    def start_page(page_num: int, is_first: bool) -> float:
        nonlocal ops
        if ops:
            pages.append(ops)
        ops = []
        # Header banner
        rect(28, 756, 539, 64, 0.06, 0.09, 0.16)
        txt(42, 796, 15, company, bold=True, rgb=(0.98, 0.78, 0.24))
        txt(42, 779, 9, f"GSTIN: {gstin}  |  {city}  |  UPI: {upi_vpa}", rgb=(0.86, 0.90, 0.96))
        txt(42, 764, 9, "ACCOUNT LEDGER & DAILY DELIVERY STATEMENT", bold=True, rgb=(0.38, 0.92, 0.72))
        txt(440, 796, 8, f"Page {page_num}", bold=True, rgb=(0.80, 0.86, 0.95))
        if generated_at:
            txt(400, 780, 8, clip_str(generated_at, 22), rgb=(0.75, 0.82, 0.90))

        # Footer
        line(28, 42, 567, 42)
        txt(36, 28, 8, "Generated by Raju Bhai / DeliverEx Live ERP  |  Tamper-evident Audit Ledger", rgb=(0.42, 0.48, 0.56))

        y = 740.0
        if is_first:
            # 4 KPI Summary Cards
            cards = [
                ("CASH COLLECTED", f"Rs {total_cash:,}", (0.04, 0.48, 0.30)),
                ("MARKET BALANCE DUE", f"Rs {total_due:,}", (0.76, 0.14, 0.24)),
                ("DISCOUNTS GIVEN", f"Rs {total_disc:,}", (0.72, 0.45, 0.04)),
                ("BAGS (OK / DMG)", f"{total_ok} OK / {total_dmg} DMG", (0.06, 0.36, 0.62)),
            ]
            cw = 129.0
            for idx, (label, val, col) in enumerate(cards):
                cx = 28.0 + idx * (cw + 7.5)
                rect(cx, y - 44, cw, 44, 0.95, 0.97, 0.99)
                txt(cx + 8, y - 15, 7, label, bold=True, rgb=(0.40, 0.46, 0.55))
                txt(cx + 8, y - 34, 11, val, bold=True, rgb=col)
            y -= 60.0
        return y

    def draw_ledger_table_header(y: float) -> float:
        txt(30, y, 10, f"1. DELIVERY & CASH LEDGER ({len(entries)} Entries)", bold=True, rgb=(0.08, 0.14, 0.25))
        y -= 18.0
        rect(28, y - 16, 539, 20, 0.11, 0.17, 0.28)
        txt(34, y - 10, 8, "DATE / REF", bold=True, rgb=(1, 1, 1))
        txt(106, y - 10, 8, "SHOP & INVOICE", bold=True, rgb=(1, 1, 1))
        txt(238, y - 10, 8, "DRIVER", bold=True, rgb=(1, 1, 1))
        txt(312, y - 10, 8, "BAGS", bold=True, rgb=(1, 1, 1))
        txt(368, y - 10, 8, "CASH (Rs)", bold=True, rgb=(1, 1, 1))
        txt(432, y - 10, 8, "DISC (Rs)", bold=True, rgb=(1, 1, 1))
        txt(490, y - 10, 8, "STATUS", bold=True, rgb=(1, 1, 1))
        return y - 22.0

    page_num = 1
    y = start_page(page_num, is_first=True)
    y = draw_ledger_table_header(y)

    if not entries:
        txt(36, y - 14, 9, "No deliveries logged yet.", rgb=(0.45, 0.50, 0.58))
        y -= 28.0
    else:
        for idx, e in enumerate(entries):
            if y < 86.0:
                page_num += 1
                y = start_page(page_num, is_first=False)
                y = draw_ledger_table_header(y)
            if idx % 2 == 1:
                rect(28, y - 18, 539, 22, 0.96, 0.98, 1.0)

            ts = str(e.get("timestamp") or "")
            short_dt = ts[5:16] if len(ts) >= 16 else ts[:11]
            ref = str(e.get("entry_id") or "")
            shop = clip_str(e.get("customer_name") or "-", 22)
            inv = clip_str(e.get("invoice_id") or "", 12)
            drv = clip_str(e.get("driver_name") or "-", 14)
            ok_q = int(e.get("delivered_qty") or 0)
            dmg_q = int(e.get("damaged_qty") or 0)
            bags_str = f"{ok_q}" + (f"/{dmg_q}d" if dmg_q > 0 else " ok")
            cash_val = int(e.get("cash_received") or 0)
            disc_val = int(e.get("discount_amount") or 0)
            raw_st = str(e.get("tally_status") or "SYNCED")
            st_short = "PENDING" if "PENDING" in raw_st else ("REJECTED" if "REJECTED" in raw_st else "SYNCED")
            st_col = (0.75, 0.45, 0.04) if st_short == "PENDING" else ((0.76, 0.14, 0.24) if st_short == "REJECTED" else (0.04, 0.48, 0.30))

            txt(34, y - 6, 7, short_dt, rgb=(0.25, 0.32, 0.42))
            txt(34, y - 15, 7, clip_str(ref, 12), bold=True, rgb=(0.10, 0.22, 0.45))
            txt(106, y - 6, 8, shop, bold=True)
            txt(106, y - 15, 7, inv, rgb=(0.35, 0.42, 0.52))
            txt(238, y - 10, 8, drv)
            txt(312, y - 10, 8, bags_str, bold=True)
            txt(368, y - 10, 8, f"Rs {cash_val:,}", bold=True, rgb=(0.04, 0.48, 0.30))
            txt(432, y - 10, 8, f"Rs {disc_val:,}")
            txt(490, y - 10, 8, st_short, bold=True, rgb=st_col)
            line(28, y - 19, 567, y - 19)
            y -= 23.0

    # Section 2: Customer Party Balance Summary
    y -= 14.0
    if y < 140.0:
        page_num += 1
        y = start_page(page_num, is_first=False)

    txt(30, y, 10, f"2. PARTY-WISE BALANCE SUMMARY ({len(customers)} Shops)", bold=True, rgb=(0.08, 0.14, 0.25))
    y -= 18.0
    rect(28, y - 16, 539, 20, 0.11, 0.17, 0.28)
    txt(34, y - 10, 8, "SHOP / PARTY NAME", bold=True, rgb=(1, 1, 1))
    txt(215, y - 10, 8, "ROUTE", bold=True, rgb=(1, 1, 1))
    txt(325, y - 10, 8, "INVOICE", bold=True, rgb=(1, 1, 1))
    txt(405, y - 10, 8, "BALANCE DUE", bold=True, rgb=(1, 1, 1))
    txt(490, y - 10, 8, "STATUS", bold=True, rgb=(1, 1, 1))
    y -= 22.0

    for idx, c in enumerate(customers):
        if y < 74.0:
            page_num += 1
            y = start_page(page_num, is_first=False)
        if idx % 2 == 1:
            rect(28, y - 14, 539, 18, 0.96, 0.98, 1.0)
        due = int(c.get("balance_due") or 0)
        due_col = (0.04, 0.48, 0.30) if due == 0 else (0.76, 0.14, 0.24)
        txt(34, y - 9, 8, clip_str(c.get("name"), 30), bold=True)
        txt(215, y - 9, 8, clip_str(c.get("route"), 18), rgb=(0.30, 0.38, 0.48))
        txt(325, y - 9, 8, clip_str(c.get("pending_invoice_id"), 14))
        txt(405, y - 9, 8, f"Rs {due:,}", bold=True, rgb=due_col)
        txt(490, y - 9, 7, clip_str(c.get("status"), 15), bold=True, rgb=due_col)
        line(28, y - 15, 567, y - 15)
        y -= 19.0

    # Grand Totals strip
    y -= 6.0
    if y < 74.0:
        page_num += 1
        y = start_page(page_num, is_first=False)
    rect(28, y - 24, 539, 26, 0.92, 0.99, 0.95)
    txt(
        38,
        y - 15,
        9,
        f"TOTALS:  Cash Collected Rs {total_cash:,}   |   Discounts Rs {total_disc:,}   |   Open Market Balance Due Rs {total_due:,}",
        bold=True,
        rgb=(0.04, 0.42, 0.26),
    )

    pages.append(ops)
    streams = ["\n".join(p).encode("latin-1", errors="replace") for p in pages]
    return _assemble_multipage_pdf(streams)
