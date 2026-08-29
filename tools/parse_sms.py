"""
SMS Backup & Restore 백업 파일에서 고객 관리에 쓸 정보만 뽑아낸다.

뽑는 것: 발신번호 / 발신시간 / 문자내용

백업 파일은 문자 종류마다 생김새가 다르다.
  - 일반 SMS : body 에 글이 그대로 들어 있다
  - RCS      : body 가 화면 구성 JSON 이라 그 안에서 글을 캐내야 한다
  - MMS      : body 자체가 없고 <part> 안에 글이 들어 있다
이 세 가지를 모두 같은 모양으로 펴는 것이 이 파일의 역할이다.

사용법:
    python tools/parse_sms.py "D:/down/sms-....xml"              # 최근 20건
    python tools/parse_sms.py "..." --limit 5                    # 최근 5건
    python tools/parse_sms.py "..." --csv out/sms.csv            # CSV 로 저장
    python tools/parse_sms.py "..." --only-person                # 사람이 보낸 것만
"""

import argparse
import csv
import json
import sys
import xml.etree.ElementTree as ET
from datetime import datetime
from pathlib import Path

# RCS JSON 안에서 사람이 읽는 글이 담기는 열쇠들
TEXT_KEYS = ("text", "title", "description")

# 대표번호로 흔히 쓰이는 국번. 사람이 아닌 발신자를 가려내는 데 쓴다.
COMPANY_PREFIXES = ("15", "16", "18", "080", "1544", "1588", "1661")


def collect_text(node, found):
    """RCS JSON 을 훑으며 사람이 읽는 글만 모은다."""
    if isinstance(node, dict):
        for key, value in node.items():
            if key in TEXT_KEYS and isinstance(value, str) and value.strip():
                found.append(value.strip())
            else:
                collect_text(value, found)
    elif isinstance(node, list):
        for item in node:
            collect_text(item, found)


def readable_body(raw):
    """어떤 형태로 들어오든 사람이 읽는 글로 바꾼다."""
    if not raw:
        return ""
    stripped = raw.strip()
    if not stripped.startswith("{"):
        return stripped                     # 일반 문자는 그대로

    try:
        found = []
        collect_text(json.loads(stripped), found)
        # 같은 글이 여러 번 나오는 경우가 있어 순서를 지키며 중복만 걷어낸다
        seen, unique = set(), []
        for text in found:
            if text not in seen:
                seen.add(text)
                unique.append(text)
        return "\n".join(unique) if unique else stripped
    except json.JSONDecodeError:
        return stripped


def is_person(number):
    """개인 휴대폰으로 보이면 True"""
    digits = (number or "").replace("-", "").replace("+82", "0")
    if digits.startswith("010"):
        return True
    return not any(digits.startswith(p) for p in COMPANY_PREFIXES)


def parse(path):
    root = ET.parse(path).getroot()
    rows = []

    for s in root.findall("sms"):
        rows.append({
            "번호": s.get("address", ""),
            "이름": clean_name(s.get("contact_name")),
            "시간": int(s.get("date", 0)),
            "구분": "수신" if s.get("type") == "1" else "발신",
            "종류": "RCS" if s.get("imdn_message_id") else "SMS",
            "광고": s.get("maap_traffic_type") == "advertisement" or s.get("is_bot") == "1",
            "내용": readable_body(s.get("body")),
        })

    # MMS 는 body 가 없고 <part> 안에 글이 들어 있다
    for m in root.findall("mms"):
        texts = [
            p.get("text", "")
            for p in m.iter("part")
            if p.get("ct") == "text/plain" and p.get("text") not in (None, "null")
        ]
        rows.append({
            "번호": m.get("address", ""),
            "이름": clean_name(m.get("contact_name")),
            "시간": int(m.get("date", 0)),
            "구분": "수신" if m.get("msg_box") == "1" else "발신",
            "종류": "MMS",
            "광고": False,
            "내용": "\n".join(t for t in texts if t.strip()),
        })

    rows.sort(key=lambda r: r["시간"], reverse=True)
    return rows


def clean_name(name):
    return "" if name in (None, "(Unknown)", "null") else name


def fmt_time(millis):
    return datetime.fromtimestamp(millis / 1000).strftime("%Y-%m-%d %H:%M:%S")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("xml")
    parser.add_argument("--limit", type=int, default=20)
    parser.add_argument("--csv")
    parser.add_argument("--only-person", action="store_true",
                        help="개인 번호에서 온 것만")
    args = parser.parse_args()

    rows = parse(args.xml)
    if args.only_person:
        rows = [r for r in rows if is_person(r["번호"]) and not r["광고"]]

    if args.csv:
        out = Path(args.csv)
        out.parent.mkdir(parents=True, exist_ok=True)
        with out.open("w", encoding="utf-8-sig", newline="") as f:
            writer = csv.writer(f)
            writer.writerow(["발신시간", "발신번호", "이름", "구분", "종류", "광고", "문자내용"])
            for r in rows:
                writer.writerow([fmt_time(r["시간"]), r["번호"], r["이름"],
                                 r["구분"], r["종류"], "Y" if r["광고"] else "",
                                 r["내용"]])
        print(f"{len(rows)}건을 {out} 에 저장했습니다")
        return 0

    for i, r in enumerate(rows[:args.limit], 1):
        print("=" * 70)
        who = f'{r["번호"]}  {r["이름"]}'.strip()
        flag = "  [광고]" if r["광고"] else ""
        print(f'#{i}  {fmt_time(r["시간"])}  |  {who}  |  {r["구분"]} {r["종류"]}{flag}')
        print("-" * 70)
        print(r["내용"] or "(내용 없음)")
        print()
    return 0


if __name__ == "__main__":
    sys.exit(main())
