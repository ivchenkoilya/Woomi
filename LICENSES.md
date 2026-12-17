# Материалы и зависимости

- Персонаж смоделирован в C++ по референсам владельца проекта. Изображения в APK для иконки и виджета получены из рендера той же геометрии. Звуки приложения синтезированы для WOOMI.
- [Gorilla WebSocket 1.5.3](https://github.com/gorilla/websocket/tree/v1.5.3) © 2013 The Gorilla WebSocket Authors, [BSD-2-Clause](docs/websocket-license.md).
- [tun2socks 2.6.0](https://github.com/xjasonlyu/tun2socks/tree/v2.6.0) © 2019 Jason Lyu, [MIT](docs/tun2socks-license.md). Использованы сетевой стек, адаптеры и библиотека Shadowsocks.
- [gVisor](https://github.com/google/gvisor), [btree](https://github.com/google/btree) — Apache 2.0. [Go](https://go.dev/LICENSE), [x/crypto](https://github.com/golang/crypto), [x/sys](https://github.com/golang/sys) и [x/time](https://github.com/golang/time) распространяются на условиях BSD. Версии модулей закреплены в [go.mod](bridge/go.mod) и [go.sum](bridge/go.sum).
- Источники узлов указаны в [README](README.md). Их списки меняются, содержимое не включено в пакет. Согласие на подключение к публичному узлу не даёт разрешения продавать доступ.
- Nunito © 2014 The Nunito Project Authors, [SIL OFL 1.1](app/src/main/res/raw/nunito_license.txt).
- [WireGuard Android tunnel](https://git.zx2c4.com/wireguard-android/tree/tunnel) — Apache 2.0 для Java-части. Включает нативные компоненты с отдельными условиями. [wireguard-go](https://git.zx2c4.com/wireguard-go/tree/LICENSE) — MIT. WireGuard — товарный знак его владельца. WOOMI не является официальным клиентом проекта.
- [AndroidX, Compose, Material Icons](https://android.googlesource.com/platform/frameworks/support/), [Kotlin](https://github.com/JetBrains/kotlin), [coroutines](https://github.com/Kotlin/kotlinx.coroutines), [ZXing](https://github.com/zxing/zxing), [Gradle Wrapper](https://github.com/gradle/gradle) — Apache 2.0. [Текст лицензии](https://www.apache.org/licenses/LICENSE-2.0).
- JUnit 4 — EPL 1.0, только тесты. Проверка транзитивных зависимостей перед коммерческим распространением обязательна. Список для каждой сборки доступен через Gradle dependencies.
