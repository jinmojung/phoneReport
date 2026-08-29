"""
통화 녹음 -> 텍스트 변환 (로컬 Whisper, 무료)

3단계 검증용. 유료 STT 서비스에 가입하기 전에
"통화 음질에서 한국어가 제대로 받아써지는가"를 먼저 확인한다.

사용법:
    python tools/transcribe.py                    # samples/Call 전체, small 모델
    python tools/transcribe.py --model large-v3   # 정확도 우선
    python tools/transcribe.py --file "경로.m4a"  # 파일 하나만

결과는 화면에 출력하고 out/ 아래에 .txt 로도 저장한다.
"""

import argparse
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_DIR = ROOT / "samples" / "Call"
OUT_DIR = ROOT / "out"


def format_timestamp(seconds: float) -> str:
    minutes, secs = divmod(int(seconds), 60)
    return f"{minutes:02d}:{secs:02d}"


def transcribe(model, path: Path) -> dict:
    print(f"\n{'=' * 70}")
    print(f"파일: {path.name}")
    print(f"{'=' * 70}")

    started = time.time()
    segments, info = model.transcribe(
        str(path),
        language="ko",
        beam_size=5,
        vad_filter=True,           # 무음 구간을 걸러 환각(hallucination)을 줄인다
        vad_parameters={"min_silence_duration_ms": 500},
    )

    lines = []
    for seg in segments:  # 제너레이터라 여기서 실제 변환이 진행된다
        stamp = f"[{format_timestamp(seg.start)} - {format_timestamp(seg.end)}]"
        text = seg.text.strip()
        print(f"{stamp} {text}")
        lines.append(f"{stamp} {text}")

    elapsed = time.time() - started
    duration = info.duration

    print(f"\n--- 길이 {duration:.1f}초 / 변환 {elapsed:.1f}초 "
          f"(실시간 대비 {duration / elapsed:.1f}배) ---")

    return {
        "name": path.name,
        "duration": duration,
        "elapsed": elapsed,
        "text": "\n".join(lines),
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", default="small",
                        help="tiny / base / small / medium / large-v3")
    parser.add_argument("--file", help="파일 하나만 변환")
    args = parser.parse_args()

    if args.file:
        targets = [Path(args.file)]
    else:
        targets = sorted(p for p in DEFAULT_DIR.glob("*")
                         if p.suffix.lower() in {".m4a", ".mp3", ".wav", ".ogg", ".amr"})

    if not targets:
        print(f"변환할 파일이 없습니다: {DEFAULT_DIR}")
        return 1

    from faster_whisper import WhisperModel

    print(f"모델 로딩: {args.model} (처음이면 내려받느라 시간이 걸립니다)")
    load_started = time.time()
    # GPU 없이 CPU 에서 돌린다. int8 양자화로 속도를 확보한다.
    model = WhisperModel(args.model, device="cpu", compute_type="int8")
    print(f"로딩 완료 ({time.time() - load_started:.1f}초)")

    OUT_DIR.mkdir(exist_ok=True)
    results = []
    for path in targets:
        if not path.exists():
            print(f"없는 파일 건너뜀: {path}")
            continue
        result = transcribe(model, path)
        results.append(result)
        out_path = OUT_DIR / f"{path.stem}.{args.model}.txt"
        out_path.write_text(result["text"], encoding="utf-8")

    print(f"\n{'=' * 70}")
    print(f"완료: {len(results)}건, 결과는 {OUT_DIR} 에 저장")
    for r in results:
        print(f"  - {r['name']}: {r['duration']:.0f}초 -> {r['elapsed']:.0f}초 소요")
    return 0


if __name__ == "__main__":
    sys.exit(main())
