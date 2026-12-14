# Pixel용 KT VoLTE

[English](README.md) | **한국어**

KT SIM을 쓰는 구글 픽셀(Google Pixel)에서 VoLTE를 켜 주고, 재부팅할 때마다 다시 켜 주는
Android 앱입니다. KT SIM은 MCC 450 / MNC 08로 구분합니다. 루팅, Shizuku, PC 모두 필요 없습니다.

<img src="docs/screenshots/status.png" width="300" alt="앱의 메인 화면: KT VoLTE 사용 가능, 설정이 적용되고 등록된 상태"> <img src="docs/screenshots/sim-settings.png" width="300" alt="VoLTE 스위치가 켜져 있는 Android의 KT SIM 설정 화면">

지금까지 Pixel 9 Pro에서만 테스트했습니다.

앱이 하는 일은 KT SIM의 통신사 설정(carrier config) 값 두 개를 바꾸는 것뿐입니다.

```
carrier_volte_available_bool = true
ims.ims_user_agent_string    = TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD
```

사용자가 따로 정할 값은 없습니다. 두 값은
`app/src/main/java/net/suhock/ktvolte/Policy.kt`에 정의되어 있습니다.

## 바탕이 된 프로젝트

이 앱은 세 오픈소스 프로젝트 덕분에 만들 수 있었습니다.

* **[IMS for Pixel](https://github.com/svenuks/ImsForPixel)** (svenuks). 이 앱의 방식은 여기서
  왔습니다. 휴대전화 안에서 ADB 클라이언트를 실행해 무선 디버깅으로 페어링하고, 셸의 권한을
  빌린 인스트루멘테이션(instrumentation)으로 통신사 설정을 재정의합니다. SIM 슬롯별로 IMS를
  재설정하는 것, `Instrumentation.finish()`를 보호하는 것, 빠른 설정 타일을 두는 것도 이
  프로젝트의 아이디어입니다.
* **[Pixel IMS](https://github.com/kyujin-cho/pixel-volte-patch)** (kyujin-cho, GPL-3.0). 통신사
  설정 재정의, 브로커 인스트루멘테이션, Android 17에서 바뀐 점을 참고했습니다.
* **[KeepADB](https://github.com/m00sfett/KeepADB)** (m00sfett, AGPL-3.0). 무선 디버깅을 켜고
  끄는 방법, 루프백에서 포트를 찾는 방법, ADB 키 만료와 Wi-Fi 신뢰 처리를 참고했습니다.

코드를 가져와 고쳐 쓴 곳은 두 군데입니다.

* `Adb.kt`의 `findAdbPort()`와 `speaksAdbTls()`는 KeepADB의 `LoopbackAdbScan.java`에서
  가져왔습니다. 이 부분에는 AGPL-3.0이 그대로 적용됩니다.
* `Broker.kt`의 `onCreate()`/`start()` 구조와 `connectUiAutomation()`은 Pixel IMS의
  `BrokerInstrumentation.kt`(GPL-3.0)에서 가져왔습니다.

사용한 라이브러리, Android 17 조사에 참고한 자료, 라이선스 세부 사항은
[NOTICE.md](NOTICE.md)(영문)에 있습니다. 앱의 **정보 및 라이선스** 화면에서도 같은 크레딧과
라이선스 전문을 볼 수 있습니다.

## 작동 원리

Android는 이 값을 셸만 재정의할 수 있게 하고, 전화 프로세스가 다시 시작되면 재정의를
지웁니다. 재부팅할 때마다 사라진다는 뜻입니다. 그래서 앱은 Android의 *무선 디버깅*과 한 번
페어링해 두고, 휴대전화 안에서 ADB 클라이언트로 동작합니다. 재부팅 후에는 다음 순서로
진행합니다.

1. 초기 설정 때 받아 둔 `WRITE_SECURE_SETTINGS` 권한으로 무선 디버깅을 켭니다.
2. `127.0.0.1`에 연결합니다.
3. `am instrument --no-restart`로 앱 자신의 인스트루멘테이션을 실행합니다. 인스트루멘테이션은
   셸의 권한으로 두 값을 한 번에 쓰고, 제대로 들어갔는지 확인한 다음, IMS를 한 번 재시작하고
   IMS 등록 상태를 읽습니다.
4. 무선 디버깅을 다시 끕니다.

구현 세부 사항, 개발 과정에서 조사한 내용, Android 17의 제약은
[docs/TECHNICAL.md](docs/TECHNICAL.md)(영문)에 있습니다.

## 초기 설정

휴대전화에서 한 번만 하면 됩니다. 끝날 때까지 앱 화면에 단계별 체크리스트가 나오고, 단계마다
버튼이 있습니다.

<img src="docs/screenshots/setup.png" width="300" alt="초기 설정 체크리스트: 전화 권한, 알림, 개발자 옵션, Wi-Fi, 페어링, 권한, 적용">

1. [최신 릴리스](https://github.com/suhock/ktvolte/releases/latest)에서 APK를 받아 설치하고
   **KT VoLTE**를 엽니다. 전화 권한과 알림을 허용합니다.
2. 개발자 옵션을 켭니다. 설정 → 휴대전화 정보에서 *빌드 번호*를 7번 탭하면 됩니다.
3. 집 Wi-Fi에 연결한 상태에서 개발자 옵션 → **무선 디버깅**을 켜고 **이 네트워크에서 항상
   허용**을 선택합니다. 재부팅 후 묻지 않고 VoLTE가 복원되었으면 하는 다른 Wi-Fi에서도 똑같이
   해 둡니다. 메시 Wi-Fi에서는 AP마다 한 번씩 해야 합니다.
4. 앱에서 **페어링 시작**을 누릅니다. 개발자 옵션이 열리고 무선 디버깅 항목이 강조되어
   보입니다. 그 항목으로 들어가 **페어링 코드로 기기 페어링**을 누르고, 코드가 나온 화면을
   그대로 둡니다.
5. 알림 창을 내려 **KT VoLTE 페어링** 알림의 **코드 입력**을 누르고 6자리 숫자를 입력합니다.
   앱이 페어링 서비스를 찾지 못하면 포트와 코드를 함께 입력합니다. 예: `37123 482913`

   <img src="docs/screenshots/pairing-code.png" width="300" alt="6자리 Wi-Fi 페어링 코드가 표시된 Android의 기기 페어링 대화상자"> <img src="docs/screenshots/pairing-notification.png" width="300" alt="코드를 입력한 KT VoLTE 페어링 알림">

6. 페어링이 끝나면 앱이 그 ADB 연결로 필요한 것을 스스로 부여합니다.
   * `WRITE_SECURE_SETTINGS`. 무선 디버깅을 켜고 끄는 데 씁니다.
   * `READ_PHONE_STATE`와 `POST_NOTIFICATIONS`.
   * 배터리 최적화 예외(`cmd deviceidle whitelist`). 이것이 없으면 Android가 재부팅 후에
     실행할 작업을 며칠씩 미룰 수 있습니다.

   이어서 설정을 적용합니다. 화면에 *적용됨 / 적용됨 / 등록됨*이 나오면 끝난 것입니다.
7. 무선 디버깅은 다시 꺼도 됩니다. 앱은 필요한 몇 초 동안만 켭니다.

개발자 옵션은 켜 두어야 합니다. 끄면 ADB 자체가 꺼집니다.

6단계의 권한은 PC에서 부여할 수도 있습니다.
`adb shell pm grant net.suhock.ktvolte android.permission.WRITE_SECURE_SETTINGS`. 이 경우에도
페어링은 해야 합니다.

앱은 한국어와 영어로 제공되며, 휴대전화의 언어나 앱별 언어 설정을 따릅니다.

## 화면

맨 위 줄은 지금 상태와 해야 할 일을 알려 줍니다. *KT VoLTE 사용 가능*, *Wi-Fi 연결 대기 중*,
*적용되지 않음: 신뢰하지 않는 Wi-Fi입니다* 같은 문구가 나옵니다. 그 아래에 **지금 적용**
버튼이 있습니다.

**세부정보**에는 맨 위 줄의 근거가 되는 값이 나옵니다.

| 항목 | 의미 |
|---|---|
| KT SIM | KT 회선이 들어 있는 슬롯, 그리고 SIM인지 eSIM인지 |
| VoLTE 설정 | Android가 알려 주는 `carrier_volte_available_bool` 값: 적용됨 / 적용되지 않음 |
| KT 사용자 에이전트 | `ims.ims_user_agent_string`에 대한 같은 정보 |
| VoLTE 등록 | 휴대전화가 켜진 뒤 앱이 마지막으로 실행되었을 때 IMS 스택이 보고한 상태: 등록됨 / 등록되지 않음 / 알 수 없음. VoLTE 스위치를 보고 추측한 값이 아닙니다 |
| 이 휴대전화의 KT 기본 설정 | 앱의 재정의가 없을 때 KT 설정이 어떤 상태인지. 부팅할 때마다 앱이 값을 쓰기 전에 한 번 읽습니다. *VoLTE 꺼짐*이나 *VoLTE는 켜져 있지만 KT 사용자 에이전트가 없음*이면 앱이 필요하고, *이미 설정됨*이면 필요하지 않으며 맨 위 줄에도 그렇게 나옵니다. 설치하고 처음 재부팅하기 전까지는 *다음에 다시 시작할 때 확인*으로 나옵니다 |
| 마지막 적용 | 두 값을 마지막으로 쓰고 확인한 시각 |
| 자동 복원 | 켜짐 / 꺼짐 |

그 아래에는 **자동 복원 켜기/끄기**, **기본값으로 복원**(KT 슬롯의 재정의를 지우고 자동 복원을
끕니다), **진단 로그 보기**와 **진단 로그 공유**가 있습니다. 공유되는 로그에는 앱과 Android의
버전, SIM 상태가 들어가며, 전화번호나 식별자는 들어가지 않습니다.

### 빠른 설정 타일

<img src="docs/screenshots/tile.png" width="300" alt="사용 가능 상태를 표시하는 KT VoLTE 빠른 설정 타일">

빠른 설정 편집 화면에서 *KT VoLTE*를 추가합니다. 타일에는 *사용 가능*, *적용됨*, *탭하여 적용*
중 하나가 나옵니다. 타일을 누르면 설정을 적용하면서 앱을 엽니다. Android의 허용 대화상자가
빠른 설정 패널에 가려지지 않게 하기 위해서입니다.

### 알림

알림 채널은 두 개입니다. *조치 필요*는 초기 설정, 페어링, 신뢰하지 않는 Wi-Fi를 알립니다.
*상태*는 소리 없이 표시되는 채널로, 적용됨, 아직 등록되지 않음, 자주 쓰는 Wi-Fi를 신뢰하라는
일회성 팁이 여기에 속합니다. 재부팅 후 복원이 문제없이 끝나면 아무 소리도 나지 않습니다.

## 재부팅 후

복원하려면 Wi-Fi가 있어야 합니다. Android가 Wi-Fi 없이는 무선 디버깅을 실행하지 않기
때문입니다. Wi-Fi가 없으면 앱은 기다리고, 연결될 때까지 VoLTE는 꺼져 있습니다.

**이 네트워크에서 항상 허용**을 선택해 둔 Wi-Fi에서는 알아서 복원됩니다. 그 밖의 Wi-Fi에서는
Android가 먼저 묻습니다.

<img src="docs/screenshots/allow-dialog.png" width="300" alt="이 네트워크에서 무선 디버깅을 허용할지 묻는 Android 대화상자">

1분 안에 **허용**을 누르면 그 연결에서 설정이 적용됩니다. **이 네트워크에서 항상 허용**도 함께
선택하면 그 Wi-Fi에서는 다시 묻지 않습니다. 대화상자를 놓치면 앱이 알림을 띄웁니다. 알림에서
**이 Wi-Fi에서 적용**을 누른 다음 허용을 누르면 됩니다. 알림까지 그냥 두면, 이 Wi-Fi를 벗어나
다른 Wi-Fi에 연결되는 즉시 다시 시도하고(모바일 데이터가 켜져 있어야 합니다), 그러지 않는
동안에는 15분마다 확인합니다.

*USB 디버깅 권한 승인 취소* 등으로 Android가 페어링을 취소하면 앱이 알려 줍니다. 그때는 초기
설정을 다시 하면 됩니다.

제약 사항 전체는
[docs/TECHNICAL.md](docs/TECHNICAL.md#android-version-specific-limitations)(영문)에 있습니다.

## 빌드 및 테스트

* 빌드 방법은 [docs/BUILD.md](docs/BUILD.md)(영문)에 있습니다. 요약하면
  `./gradlew testDebugUnitTest :spake2:test lintDebug assembleRelease`입니다.
* `app/src/test`의 단위 테스트는 설정값 구성, KT 판별, 복원 여부 결정, 상태 문구, 재시도와
  백오프, 출력 파싱을 다룹니다.
* [docs/HARDWARE_TEST.md](docs/HARDWARE_TEST.md)(영문)는 실제 휴대전화에서 하는 수동 테스트
  절차입니다. 통화 중 LTE 유지, 재부팅, Wi-Fi 끊김, 기본값으로 복원을 확인합니다. Android 17이
  설치된 Pixel 9 Pro(앱 1.0.2)에서 초기 설정, 적용, IMS 등록, 재부팅 후 복원은 통과했습니다.
  통화, Wi-Fi 끊김, 기본값으로 복원 단계는 이 기기에서 아직 해 보지 않았습니다.
* 결과 전체는 [docs/TEST_RESULTS.md](docs/TEST_RESULTS.md)(영문)에 있습니다.

## 개인정보 및 보안

분석 도구, 광고, 업데이트 확인이 없고 네트워크 요청도 하지 않습니다. 앱이 여는 소켓은
`127.0.0.1`로 가는 것 하나뿐입니다. 요청하는 권한은 다음과 같습니다.

* `INTERNET`. 위의 루프백 연결에 필요합니다.
* `ACCESS_NETWORK_STATE`. 복원 작업이 Wi-Fi를 기다리는 데 씁니다.
* `RECEIVE_BOOT_COMPLETED`.
* `READ_PHONE_STATE`.
* `POST_NOTIFICATIONS`.
* `WRITE_SECURE_SETTINGS`.

ADB 키는 Android Keystore에 보관된 키로 암호화하며, 백업에서 제외됩니다. 실행이 끝나면 무선
디버깅은 실행 전 상태로 돌아갑니다. 앱이 도중에 비정상 종료되어도 마찬가지입니다.

## 라이선스

Copyright © 2026 Matthew Suhocki. 소스 코드는 <https://github.com/suhock/ktvolte>에 있습니다.

라이선스는 GPL-3.0-or-later입니다. GPL-3.0 의존성인 Kadb의 SPAKE2 때문에 이 라이선스를 따라야
합니다. KeepADB에서 가져온 코드에는 AGPL-3.0이 그대로 적용됩니다. 크레딧, 가져온 코드, 서드파티
구성 요소는 [NOTICE.md](NOTICE.md)에 정리되어 있습니다.
