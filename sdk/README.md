# TeamTalk 5 SDK для TeamTalk Next

[Проект](../README.md) · [Android-клиент](../client/README.md) · [Лицензия BearWare](LICENSE.txt) · [История версий](ChangeLog.txt)

Ветка содержит исходный код TeamTalk 5 и изменения для Android-клиента. Интерфейс [TeamTalkBase](Library/TeamTalkJNI/src/dk/bearware/TeamTalkBase.java) связывает Java с [JNI](Library/TeamTalkJNI/jni/teamtalk-jni.cpp) и [C API](Library/TeamTalk_DLL/TeamTalk.h).

## Микрофонный эквалайзер

Метод `setMicrophoneEqualizer(float[] gainsDb)` передаёт усиление в децибелах через `TT_SetMicrophoneEqualizer` в голосовой поток. Порядок полос фиксирован.

| Полоса | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Частота, Гц | 60 | 120 | 250 | 500 | 1000 | 2000 | 4000 | 8000 | 16000 |

Для нейтрального режима передайте девять нулей. [AudioThread](Library/TeamTalkLib/teamtalk/client/AudioThread.cpp) пропускает полосы с нулевым усилением и частотами от половины частоты дискретизации. При 16 кГц полосы 8 и 16 кГц отключены. Коэффициенты пересчитываются при изменении настроек или формата. У каждого канала своя история фильтра.

В клиенте также есть [Java-обработка PCM](../client/src/main/java/org/nekit/ttproplus/backend/MicrophoneEqualizer.java). Проверяйте выбранный путь захвата отдельно. Наличие метода в JAR само по себе не подтверждает наличие JNI-реализации в SO.

## Камера и демонстрация экрана

Камера и режим «Плавное видео» используют [LiveVideo](../client/src/main/java/org/nekit/ttproplus/utils/LiveVideo.java). JNI преобразует кадры RGBA в I420. Вызов TT_StartExternalVideo привязывает поток к каналу, TT_SubmitExternalVideo передаёт кадр кодировщику, а TT_StopExternalVideo завершает соответствующий сеанс. Токен позволяет отличить текущую передачу от предыдущей при смене камеры.

[VideoThread](Library/TeamTalkLib/teamtalk/client/VideoThread.cpp) оставляет в очереди один свежий исходный кадр. Кодировщик VP8 работает с VPX_DL_REALTIME и интервалом между ключевыми кадрами до одной секунды при целевой частоте. Получатели подписываются на видеопоток. Для видеопоказа экрана дополнительно проверяется право на рабочий стол.

В режиме «Рабочий стол» клиент передаёт RGB-кадр через `sendDesktopWindow`. [DesktopShare](Library/TeamTalkLib/teamtalk/client/DesktopShare.cpp) выделяет изменённые блоки и ищет дубликаты до сжатия. Для уникальных блоков одного кадра используется общий объект zlib со сбросом между блоками. Каждый блок по-прежнему распаковывается независимо.

При диагностике разделяйте время преобразования NV21, время сжатия и ожидание сетевого подтверждения. Сравнивайте одинаковые разрешения, частоту захвата и режим энергосбережения. Проверьте однотонный кадр, движение, поворот экрана, переподключение и остановку камеры во время передачи.

## Обновление Android-библиотек

1. Подготовьте зависимости по [руководству TeamTalkLib](Library/TeamTalkLib/README.md). Корневой проект CMake находится в этой папке. Для каждой ABI нужен отдельный каталог сборки.
2. Соберите цель `TeamTalk5-jni` с Android NDK r29 для `arm64-v8a` и `armeabi-v7a`. При изменении Java-интерфейса обновите [TeamTalk5.jar](../client/libs/README.md).
3. Проверьте экспорт `Java_dk_bearware_TeamTalkBase_setMicrophoneEqualizer` в каждой SO и перенесите её в соответствующую папку `client/src/main/jniLibs/<ABI>/`.
4. Соберите [клиент](../client/README.md) и проверьте передачу звука на втором устройстве. После смены канала убедитесь, что настройка эквалайзера сохраняется.

## Другие компоненты

[Клиенты BearWare](Client/) · [Сервер](Server/) · [Python](Library/TeamTalkPy/README.md) · [.NET](Library/TeamTalk.NET/README.md) · [Rust](Library/teamtalk_rust/README.md) · [Документация API](Documentation/TeamTalk/README.md)
