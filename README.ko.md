# Pixel용 KT VoLTE

[English](README.md) | **한국어**

KT SIM(MCC 450 / MNC 08)을 사용하는 구글 픽셀(Google Pixel)에서 VoLTE를 켜고, 재부팅할 때마다 자동으로 다시 켜 주는 단독 실행형 Android 앱입니다. 루팅, Shizuku, PC가 필요하지 않습니다.

<img src="docs/screenshots/status.png" width="300" alt="앱의 메인 화면: KT VoLTE 사용 가능, 설정이 적용되고 등록된 상태"> <img src="docs/screenshots/sim-settings.png" width="300" alt="VoLTE 스위치가 켜져 있는 Android의 KT SIM 설정 화면">

* **재부팅 후 자동 복원.** 신뢰하는 Wi-Fi에 연결되면 따로 조작하지 않아도 VoLTE가 다시 켜집니다.
* **PC 없이 설정.** Android의 무선 디버깅과 한 번 페어링하면 앱이 필요한 권한을 스스로 부여합니다.
* **무선 디버깅을 켜 둘 필요 없음.** 앱이 필요할 때만 무선 디버깅을 켰다가 이전 상태로 되돌립니다. 네트워크 요청은 하지 않습니다.
* **앱이 계속 필요한지 확인.** 재부팅할 때마다 휴대전화의 KT 기본 설정이 이미 VoLTE를 지원하는지 확인하고, 그렇다면 알려 줍니다.

이 앱은 KT SIM의 통신사 설정(carrier config) 중 다음 두 값만 변경합니다.

```
carrier_volte_available_bool = true
ims.ims_user_agent_string    = TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD
```

사용자가 따로 설정할 항목은 없습니다. 두 값은 `app/src/main/java/net/suhock/ktvolte/Policy.kt`에 정의되어 있습니다.

## 바탕이 된 프로젝트

이 앱은 다음 세 오픈소스 프로젝트가 있었기에 만들 수 있었습니다.

* **[IMS for Pixel](https://github.com/svenuks/ImsForPixel)** (svenuks). 이 앱은 이 프로젝트와 같은 방식을 사용합니다. 휴대전화에서 실행되는 ADB 클라이언트가 무선 디버깅으로 연결해 인스트루멘테이션(instrumentation)을 실행하고, 인스트루멘테이션이 셸 권한으로 통신사 설정을 재정의합니다. SIM 슬롯별 IMS 재설정, `Instrumentation.finish()` 보호, 빠른 설정 타일도 이 프로젝트에서 얻은 아이디어입니다.
* **[Pixel IMS](https://github.com/kyujin-cho/pixel-volte-patch)** (kyujin-cho, GPL-3.0). 통신사 설정 재정의, 브로커 인스트루멘테이션, Android 17에서 바뀐 점을 참고했습니다.
* **[KeepADB](https://github.com/m00sfett/KeepADB)** (m00sfett, AGPL-3.0). 무선 디버깅을 켜고 끄는 방법, 루프백에서 포트를 찾는 방법, ADB 키 만료와 신뢰하는 Wi-Fi를 처리하는 방법을 참고했습니다.

다음 코드는 위 프로젝트의 코드를 수정해 사용한 것입니다.

* `Adb.kt`의 `findAdbPort()`와 `speaksAdbTls()`는 KeepADB의 `LoopbackAdbScan.java`를 수정한 것입니다. 이 코드에는 AGPL-3.0이 그대로 적용됩니다.
* `Broker.kt`의 `onCreate()`/`start()` 구조와 `connectUiAutomation()`은 Pixel IMS의 `BrokerInstrumentation.kt`(GPL-3.0)를 수정한 것입니다.

사용한 라이브러리, Android 17 관련 참고 자료, 라이선스에 대한 자세한 내용은 [NOTICE.md](NOTICE.md)(영문)를 참고하세요. 앱의 **정보 및 라이선스** 화면에서도 크레딧과 라이선스 전문을 볼 수 있습니다.

## 작동 원리

Android에서는 셸만 이 값을 재정의할 수 있으며, 재정의한 값은 재부팅 등으로 전화 프로세스가 다시 시작되면 사라집니다. 그래서 앱을 Android의 *무선 디버깅*과 한 번 페어링해 두면, 앱이 휴대전화에서 ADB 클라이언트로 동작합니다. 재부팅 후 앱은 다음 작업을 수행합니다.

1. 초기 설정에서 받은 `WRITE_SECURE_SETTINGS` 권한으로 무선 디버깅을 켭니다.
2. `127.0.0.1`에 연결합니다.
3. `am instrument --no-restart`로 앱의 인스트루멘테이션을 실행합니다. 인스트루멘테이션은 셸 권한으로 두 값을 한 번에 쓰고 제대로 적용되었는지 확인합니다. 그런 다음 IMS를 한 번 재시작하고 IMS 등록 상태를 확인합니다.
4. 무선 디버깅을 다시 끕니다.

구현 방식, 개발 중에 확인한 내용, Android 17의 제약 사항은 [docs/TECHNICAL.md](docs/TECHNICAL.md)(영문)를 참고하세요.

## 초기 설정

Android 15 이상이 필요하며, Pixel 9 Pro에서 테스트했습니다. 초기 설정은 한 번만 하면 되고, 모든 과정을 휴대전화에서 할 수 있습니다. 설정이 끝날 때까지 앱에 단계별 버튼이 있는 체크리스트가 표시됩니다.

<img src="docs/screenshots/setup.png" width="300" alt="초기 설정 체크리스트: 전화 권한, 알림, 개발자 옵션, Wi-Fi, 페어링, 권한, 적용">

1. [최신 릴리스](https://github.com/suhock/ktvolte/releases/latest)에서 APK를 받아 설치하고 **KT VoLTE**를 엽니다. 전화 및 알림 권한을 허용합니다.
2. 설정 → 휴대전화 정보에서 *빌드 번호*를 7번 탭해 개발자 옵션을 켭니다.
3. 집 Wi-Fi에 연결한 상태에서 개발자 옵션 → **무선 디버깅**을 켜고 **이 네트워크에서 항상 허용**을 선택합니다. VoLTE가 자동으로 복원되기를 원하는 다른 Wi-Fi에서도 똑같이 설정합니다. 메시 Wi-Fi에서는 AP마다 한 번씩 설정해야 합니다.
4. 앱에서 **페어링 시작**을 누릅니다. 개발자 옵션이 열리고 무선 디버깅 항목이 강조 표시됩니다. 이 항목을 열어 **페어링 코드로 기기 페어링**을 누르고, 코드가 표시된 화면을 그대로 둡니다.
5. 알림 창을 내려 **KT VoLTE 페어링** 알림에서 **코드 입력**을 누르고 6자리 코드를 입력합니다. 앱이 페어링 서비스를 찾지 못하면 `37123 482913`처럼 포트와 코드를 함께 입력합니다.

   <img src="docs/screenshots/pairing-code.png" width="300" alt="6자리 Wi-Fi 페어링 코드가 표시된 Android의 기기 페어링 대화상자"> <img src="docs/screenshots/pairing-notification.png" width="300" alt="코드를 입력한 KT VoLTE 페어링 알림">

6. 페어링이 끝나면 앱이 ADB 연결을 통해 다음 권한을 스스로 부여합니다.
   * `WRITE_SECURE_SETTINGS`: 무선 디버깅을 켜고 끄는 데 필요합니다.
   * `READ_PHONE_STATE`, `POST_NOTIFICATIONS`
   * 배터리 최적화 예외(`cmd deviceidle whitelist`): 예외로 설정하지 않으면 재부팅 후 실행할 작업을 Android가 며칠씩 미룰 수 있습니다.

   그런 다음 설정을 적용합니다. 완료되면 화면에 *적용됨 / 적용됨 / 등록됨*이 표시됩니다.
7. 이제 무선 디버깅을 꺼도 됩니다. 앱이 필요할 때마다 잠깐씩 켭니다.

개발자 옵션은 계속 켜 두세요. 개발자 옵션을 끄면 ADB를 전혀 사용할 수 없습니다.

`WRITE_SECURE_SETTINGS` 권한은 PC에서 `adb shell pm grant net.suhock.ktvolte android.permission.WRITE_SECURE_SETTINGS`를 실행해 부여할 수도 있습니다. 이 경우에도 앱을 페어링해야 합니다.

앱은 한국어와 영어를 지원합니다. Android의 앱별 언어 설정에서 다른 언어를 선택하지 않으면 휴대전화의 언어를 따릅니다.

## 앱 화면

화면 맨 위에는 *KT VoLTE 사용 가능*, *Wi-Fi 연결 대기 중*, *적용되지 않음: 신뢰하지 않는 Wi-Fi입니다*처럼 현재 상태와 필요한 조치가 표시됩니다. 그 아래에 **지금 적용** 버튼이 있습니다.

**세부정보**에서는 현재 상태에 대한 자세한 정보를 볼 수 있습니다.

| 항목 | 의미 |
|---|---|
| KT SIM | KT 회선이 있는 슬롯과 SIM 종류(실물 SIM 또는 eSIM) |
| VoLTE 설정 | `carrier_volte_available_bool`에 앱이 설정한 값이 적용되었는지 여부: 적용됨 / 적용되지 않음 |
| KT 사용자 에이전트 | `ims.ims_user_agent_string`에 앱이 설정한 값이 적용되었는지 여부: 적용됨 / 적용되지 않음 |
| VoLTE 등록 | 휴대전화를 켠 후 앱이 마지막으로 실행되었을 때 IMS 스택이 보고한 상태: 등록됨 / 등록되지 않음 / 알 수 없음. VoLTE 스위치의 상태가 아니라 실제 등록 상태입니다 |
| 이 휴대전화의 KT 기본 설정 | 앱이 값을 변경하지 않았을 때의 KT 설정. 재부팅할 때마다 앱이 값을 변경하기 전에 한 번 확인합니다. *VoLTE가 꺼져 있어* 또는 *VoLTE는 켜져 있지만 KT 사용자 에이전트가 없어*로 시작하는 문구가 표시되면 앱이 필요합니다. *이미 설정되어 있어*라고 표시되면 앱이 필요하지 않으며, 화면 맨 위에도 그렇게 표시됩니다. 앱을 설치한 후 처음 재부팅할 때까지는 *다음에 다시 시작하면 확인합니다*로 표시됩니다 |
| 마지막 적용 | 두 값을 마지막으로 쓰고 확인한 시각 |
| 자동 복원 | 자동 복원 사용 여부: 켜짐 / 꺼짐 |

세부정보 아래에는 **자동 복원 켜기/끄기**, **기본값으로 복원**, **진단 로그 보기**, **진단 로그 공유** 버튼이 있습니다. 기본값으로 복원하면 KT SIM 슬롯의 재정의가 삭제되고 자동 복원이 꺼집니다. 공유하는 로그에는 앱 버전, Android 버전, SIM 상태가 포함되지만 전화번호나 식별자는 포함되지 않습니다.

### 빠른 설정 타일

<img src="docs/screenshots/tile.png" width="300" alt="사용 가능 상태를 표시하는 KT VoLTE 빠른 설정 타일">

빠른 설정 편집 화면에서 *KT VoLTE* 타일을 추가할 수 있습니다. 타일에는 *사용 가능*, *적용됨*, *탭하여 적용* 중 하나가 표시됩니다. 타일을 누르면 앱이 열립니다. *탭하여 적용*이 표시되어 있을 때 누르면 설정도 함께 적용됩니다. 휴대전화가 잠겨 있으면 먼저 잠금을 해제해야 합니다.

### 알림

앱에는 두 가지 알림 채널이 있습니다. *조치 필요*는 초기 설정, 페어링, 신뢰하지 않는 Wi-Fi와 관련된 알림입니다. *상태*는 무음 알림으로, 설정이 적용되었거나 VoLTE가 아직 등록되지 않았을 때 표시됩니다. 자주 사용하는 Wi-Fi를 신뢰하도록 권하는 팁도 한 번 표시됩니다. 재부팅 후 VoLTE가 정상적으로 복원되면 알림음이 울리지 않습니다.

## 재부팅 후

Android에서는 Wi-Fi에 연결되어 있어야 무선 디버깅을 사용할 수 있으므로, VoLTE를 복원하려면 Wi-Fi가 필요합니다. Wi-Fi가 없으면 연결될 때까지 VoLTE가 꺼져 있습니다.

**이 네트워크에서 항상 허용**을 선택한 Wi-Fi에서는 VoLTE가 자동으로 복원됩니다. 다른 Wi-Fi에서는 Android가 먼저 허용 여부를 묻습니다.

<img src="docs/screenshots/allow-dialog.png" width="300" alt="이 네트워크에서 무선 디버깅을 허용할지 묻는 Android 대화상자">

1분 안에 **허용**을 누르면 현재 연결에서 설정이 적용됩니다. **이 네트워크에서 항상 허용**도 선택하면 그 Wi-Fi에서는 다시 묻지 않습니다. 대화상자에 응답하지 않으면 앱이 알림을 표시합니다. 알림에서 **이 Wi-Fi에서 적용**을 누른 다음 **허용**을 누르세요. 알림에도 응답하지 않으면, 모바일 데이터가 켜져 있는 경우 현재 Wi-Fi를 벗어나 다른 Wi-Fi에 연결될 때 다시 시도합니다. 그 외에는 15분마다 확인합니다.

*USB 디버깅 권한 승인 취소*를 사용하는 등의 이유로 페어링이 취소되면 앱이 알려 줍니다. 이 경우 초기 설정을 다시 해야 합니다.

전체 제약 사항은 [docs/TECHNICAL.md](docs/TECHNICAL.md#android-version-specific-limitations)(영문)를 참고하세요.

## 빌드 및 테스트

* 빌드 방법은 [docs/BUILD.md](docs/BUILD.md)(영문)를 참고하세요. 기본 명령은 `./gradlew testDebugUnitTest :spake2:test lintDebug assembleRelease`입니다.
* `app/src/test`의 단위 테스트는 설정값 구성, KT SIM 감지, 복원 여부 판단, 상태 메시지, 재시도와 백오프, 출력 파싱을 확인합니다.
* [docs/HARDWARE_TEST.md](docs/HARDWARE_TEST.md)(영문)에는 휴대전화에서 앱을 직접 테스트하는 방법이 나와 있습니다. 통화 중 LTE 유지, 재부팅, Wi-Fi 끊김, 기본값으로 복원 등을 다룹니다. Android 17을 실행하는 Pixel 9 Pro(앱 버전 1.0.2)에서 초기 설정, 설정 적용, IMS 등록, 재부팅 후 복원을 성공적으로 테스트했습니다. 통화, Wi-Fi 끊김, 기본값으로 복원은 이 휴대전화에서 아직 테스트하지 않았습니다.
* 전체 테스트 결과는 [docs/TEST_RESULTS.md](docs/TEST_RESULTS.md)(영문)를 참고하세요.

## 개인정보 및 보안

앱에는 분석 도구나 광고가 없으며, 업데이트를 확인하거나 네트워크 요청을 하지 않습니다. `127.0.0.1`에만 연결합니다. 앱이 사용하는 권한은 다음과 같습니다.

* `INTERNET`: `127.0.0.1`에 연결하는 데 필요합니다.
* `ACCESS_NETWORK_STATE`: 설정을 복원하기 전에 Wi-Fi 연결을 기다리는 데 필요합니다.
* `RECEIVE_BOOT_COMPLETED`: 재부팅 후 앱을 시작하는 데 필요합니다.
* `READ_PHONE_STATE`: KT SIM을 찾는 데 필요합니다.
* `POST_NOTIFICATIONS`: 알림을 표시하는 데 필요합니다.
* `WRITE_SECURE_SETTINGS`: 무선 디버깅을 켜고 끄는 데 필요합니다.

ADB 키는 Android Keystore에 저장된 키로 암호화되며 백업에서 제외됩니다. 앱은 작업을 마칠 때마다 무선 디버깅을 이전 상태로 되돌립니다. 그 전에 앱이 비정상 종료되면 다음에 실행될 때 되돌립니다.

## 라이선스

Copyright © 2026 Matthew Suhocki. 소스 코드는 <https://github.com/suhock/ktvolte>에 있습니다.

이 앱에는 GPL-3.0-or-later 라이선스가 적용됩니다. 앱이 사용하는 Kadb의 SPAKE2 라이브러리가 GPL-3.0이기 때문입니다. KeepADB의 코드를 수정한 부분에는 AGPL-3.0이 그대로 적용됩니다. 크레딧, 수정해 사용한 코드, 서드파티 구성 요소는 [NOTICE.md](NOTICE.md)(영문)를 참고하세요.
