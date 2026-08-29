/**
 * 폰 -> 구글 드라이브 수신부
 *
 * 안드로이드 앱이 여기로 POST 하면, 사장님 구글 드라이브에 정리해서 저장한다.
 * 앱에 구글 로그인(OAuth)을 붙이지 않아도 되는 것이 이 방식의 장점이다.
 *
 * 만들어지는 구조
 *   내 드라이브/
 *     온문자/YYYYMM/YYYYMMDD          <- 하루치 문자를 담는 스프레드시트
 *     온통화/YYYYMM/받은사람.m4a       <- 통화 녹음 파일
 *
 * 설치
 *  1. script.google.com 에서 새 프로젝트 생성
 *  2. 이 파일 내용을 통째로 붙여넣기
 *  3. 아래 TOKEN 을 본인만 아는 값으로 변경 (앱에도 같은 값을 넣는다)
 *  4. 배포 > 새 배포 > 웹 앱
 *       실행 계정: 나
 *       액세스 권한: 모든 사용자
 *  5. 발급된 /exec URL 을 앱에 입력
 */

// 반드시 바꾸세요. 이 값을 아는 사람은 누구나 드라이브에 파일을 넣을 수 있습니다.
var TOKEN = 'CHANGE_ME_아무거나_긴_문자열';

var SMS_ROOT = '온문자';
var CALL_ROOT = '온통화';
var TZ = 'Asia/Seoul';

// 문자 시트의 열 구성. 앞의 5개는 고정, 나머지는 앱이 보낸 값을 그대로 쌓는다.
var SMS_HEADERS = ['수신시각', '보낸사람', '전화번호', '내용', '기타정보', '기록시각'];


function doPost(e) {
  var lock = LockService.getScriptLock();
  try {
    // 여러 건이 동시에 들어와도 행이 겹쳐 쓰이지 않도록 잠근다
    lock.waitLock(30000);

    var payload = JSON.parse(e.postData.contents);
    if (payload.token !== TOKEN) {
      return json({ ok: false, error: 'invalid token' });
    }

    switch (payload.type) {
      case 'sms':
        return json(saveSms(payload));
      case 'call':
        return json(saveCall(payload));
      default:
        return json({ ok: false, error: 'unknown type: ' + payload.type });
    }
  } catch (err) {
    return json({ ok: false, error: String(err) });
  } finally {
    lock.releaseLock();
  }
}


/** 배포가 살아있는지 브라우저로 확인하는 용도 */
function doGet() {
  return json({ ok: true, message: 'phoneReport 수신 대기중' });
}


// --------------------------------------------------------------------- 문자

/**
 * 문자를 날짜별 스프레드시트에 쌓는다.
 * payload.messages: [{ receivedAt, sender, number, body, extra }]
 */
function saveSms(payload) {
  var messages = payload.messages || [];
  if (messages.length === 0) {
    return { ok: true, saved: 0 };
  }

  var saved = 0;
  var sheetsTouched = {};

  messages.forEach(function (m) {
    var when = new Date(Number(m.receivedAt));
    var ym = Utilities.formatDate(when, TZ, 'yyyyMM');
    var ymd = Utilities.formatDate(when, TZ, 'yyyyMMdd');

    var monthFolder = getOrCreateFolder(getOrCreateFolder(DriveApp.getRootFolder(), SMS_ROOT), ym);
    var sheet = getOrCreateDailySheet(monthFolder, ymd);

    sheet.appendRow([
      when,
      m.sender || '',
      m.number || '',
      m.body || '',
      m.extra ? JSON.stringify(m.extra) : '',
      new Date()
    ]);

    sheetsTouched[ym + '/' + ymd] = true;
    saved++;
  });

  return { ok: true, saved: saved, sheets: Object.keys(sheetsTouched) };
}


/** 해당 날짜의 시트를 찾고, 없으면 헤더를 넣어 새로 만든다 */
function getOrCreateDailySheet(folder, ymd) {
  var existing = folder.getFilesByName(ymd);
  if (existing.hasNext()) {
    return SpreadsheetApp.open(existing.next()).getSheets()[0];
  }

  var spreadsheet = SpreadsheetApp.create(ymd);
  var sheet = spreadsheet.getSheets()[0];
  sheet.appendRow(SMS_HEADERS);
  sheet.setFrozenRows(1);
  sheet.setColumnWidth(1, 150);   // 수신시각
  sheet.setColumnWidth(4, 500);   // 내용

  // SpreadsheetApp.create 는 항상 루트에 만들기 때문에 원하는 폴더로 옮긴다
  DriveApp.getFileById(spreadsheet.getId()).moveTo(folder);
  return sheet;
}


// --------------------------------------------------------------------- 통화

/**
 * 통화 녹음 파일을 월별 폴더에 저장한다.
 * payload: { name, receivedAt, mimeType, dataBase64 }
 */
function saveCall(payload) {
  if (!payload.dataBase64) {
    return { ok: false, error: 'dataBase64 가 비어 있습니다' };
  }

  var when = new Date(Number(payload.receivedAt));
  var ym = Utilities.formatDate(when, TZ, 'yyyyMM');
  var monthFolder = getOrCreateFolder(getOrCreateFolder(DriveApp.getRootFolder(), CALL_ROOT), ym);

  var mimeType = payload.mimeType || 'audio/mp4';
  var extension = mimeType.indexOf('mpeg') >= 0 ? '.mp3' : '.m4a';
  var baseName = sanitize(payload.name || '이름없음');

  // 같은 사람과 한 달에 여러 번 통화하면 이름이 겹친다. 시각을 붙여 구분한다.
  var fileName = baseName + extension;
  if (monthFolder.getFilesByName(fileName).hasNext()) {
    fileName = baseName + '_' + Utilities.formatDate(when, TZ, 'yyyyMMdd_HHmmss') + extension;
  }

  var blob = Utilities.newBlob(
    Utilities.base64Decode(payload.dataBase64),
    mimeType,
    fileName
  );
  var file = monthFolder.createFile(blob);

  return { ok: true, file: file.getName(), folder: CALL_ROOT + '/' + ym, id: file.getId() };
}


// --------------------------------------------------------------------- 공통

function getOrCreateFolder(parent, name) {
  var found = parent.getFoldersByName(name);
  return found.hasNext() ? found.next() : parent.createFolder(name);
}


/** 드라이브 파일명에 쓸 수 없는 문자를 걷어낸다 */
function sanitize(name) {
  return String(name).replace(/[\\/:*?"<>|]/g, '_').trim() || '이름없음';
}


function json(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
