"""
통화 텍스트 -> 요약 (로컬 Ollama, 무료)

4단계 검증용. 변환된 통화 내용을 읽어 상담 요약을 만든다.
고객 통화 내용이 PC 밖으로 나가지 않는다.

사용법:
    python tools/summarize.py                          # out/ 의 .txt 전부
    python tools/summarize.py --file "out/어떤파일.txt"
    python tools/summarize.py --model qwen3:8b

Ollama 가 실행 중이어야 한다 (설치하면 보통 자동으로 뜬다).
"""

import argparse
import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
IN_DIR = ROOT / "out"
OUT_DIR = ROOT / "out" / "summary"
OLLAMA = "http://localhost:11434"

PROMPT = """다음은 필라테스 스튜디오에 걸려온 상담 전화를 음성인식으로 받아쓴 것입니다.

음성인식이라 오타와 잘못 들은 단어가 섞여 있습니다. 문맥으로 판단해서 이해하세요.
화자 구분이 안 되어 있으니, 말투와 내용으로 원장(응대자)과 고객을 구분하세요.

아래 형식으로 요약하세요. 해당 내용이 없는 항목은 "없음"이라고 쓰세요.
추측해서 지어내지 말고, 통화에 실제로 나온 내용만 쓰세요.

## 문의 내용
(고객이 무엇을 물어봤는지 한두 줄)

## 확정된 일정
(날짜, 시간, 종목. 정해지지 않았으면 "미정")

## 내가 보내기로 한 것
(문자, 계좌번호, 주소 등 원장이 보내주기로 약속한 것을 항목으로)

## 안내한 내용
(가격, 준비물, 시설 등 고객에게 알려준 정보를 항목으로)

## 후속 조치
(통화 후 원장이 해야 할 일을 순서대로)

---
통화 내용:
{transcript}
"""


def ollama_available() -> bool:
    try:
        with urllib.request.urlopen(f"{OLLAMA}/api/tags", timeout=5):
            return True
    except Exception:
        return False


def list_models() -> list:
    try:
        with urllib.request.urlopen(f"{OLLAMA}/api/tags", timeout=5) as resp:
            data = json.load(resp)
        return [m["name"] for m in data.get("models", [])]
    except Exception:
        return []


def summarize(model: str, transcript: str) -> str:
    payload = json.dumps({
        "model": model,
        "prompt": PROMPT.format(transcript=transcript),
        "stream": False,
        "options": {"temperature": 0.2},   # 요약은 창작이 아니므로 낮게
    }).encode("utf-8")

    request = urllib.request.Request(
        f"{OLLAMA}/api/generate",
        data=payload,
        headers={"Content-Type": "application/json"},
    )
    # 긴 통화는 시간이 걸리므로 넉넉히 기다린다
    with urllib.request.urlopen(request, timeout=900) as resp:
        return json.load(resp).get("response", "").strip()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", default="qwen3:8b")
    parser.add_argument("--file", help="파일 하나만 요약")
    args = parser.parse_args()

    if not ollama_available():
        print("Ollama 에 연결할 수 없습니다. 설치 후 실행 중인지 확인하세요.")
        print(f"  확인: {OLLAMA}/api/tags")
        return 1

    models = list_models()
    if args.model not in models:
        print(f"'{args.model}' 모델이 없습니다. 받은 모델: {models or '없음'}")
        print(f"  받기: ollama pull {args.model}")
        return 1

    targets = [Path(args.file)] if args.file else sorted(IN_DIR.glob("*.txt"))
    if not targets:
        print(f"요약할 파일이 없습니다: {IN_DIR}")
        return 1

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for path in targets:
        transcript = path.read_text(encoding="utf-8")
        if not transcript.strip():
            print(f"내용이 비어 건너뜀: {path.name}")
            continue

        print(f"\n{'=' * 70}")
        print(f"{path.name}  (모델 {args.model})")
        print(f"{'=' * 70}")

        started = time.time()
        try:
            result = summarize(args.model, transcript)
        except urllib.error.URLError as e:
            print(f"요청 실패: {e}")
            continue

        print(result)
        print(f"\n--- {time.time() - started:.1f}초 소요 ---")

        out_path = OUT_DIR / f"{path.stem}.{args.model.replace(':', '_')}.md"
        out_path.write_text(result, encoding="utf-8")

    print(f"\n결과 저장 위치: {OUT_DIR}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
