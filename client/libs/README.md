# Java-интерфейс TeamTalk

[Клиент](../README.md) подключает TeamTalk5.jar из этой папки через Gradle. Классы пакета dk.bearware вызывают методы нативной библиотеки для выбранной архитектуры.

При обновлении [SDK](../../sdk/README.md) используйте JAR и SO из одной ревизии. Проверьте Java-сигнатуру микрофонного эквалайзера командой `javap -classpath TeamTalk5.jar dk.bearware.TeamTalkBase`. В выводе ожидается `boolean setMicrophoneEqualizer(float[])`.
