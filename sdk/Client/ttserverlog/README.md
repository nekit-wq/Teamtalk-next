# Server event logging in C++

[TeamTalk Next SDK](../../README.md) · [License](../../LICENSE.txt)

This client subscribes to server events. Compare its event handling with the [Rust example](../ttserverlog_rust/README.md).

This client example asks for log in details and records all conversations to
.wav files. The example needs to use an administrator account in order to
record conversations in all channels. In other words the client example
intercepts voice conversations on the server using the intercept subscription.
