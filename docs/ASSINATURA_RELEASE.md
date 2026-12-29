# Assinatura e build de release — e-look

## 1. Keystore de upload

O build de release usa a keystore configurada em `android/key.properties` (arquivo **não versionado**, coberto pelo `.gitignore`, assim como `*.jks`).

Formato de `android/key.properties`:

```properties
storePassword=<senha da keystore>
keyPassword=<senha da chave>
keyAlias=elook
storeFile=elook-upload.jks
```

`storeFile` é relativo ao módulo `android/app` (ou use caminho absoluto).

### Gerar uma keystore local (apenas para testes/desenvolvimento)

```bash
cd android
keytool -genkeypair -v -keystore app/elook-upload.jks -alias elook \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=e-look, OU=Mobile, O=e-look, L=Brazil, ST=BR, C=BR"
```

> **Atenção:** o repositório de desenvolvimento pode conter uma keystore local de teste
> (`android/app/elook-upload.jks` com senha `elook-local-upload`, ambos ignorados pelo Git).
> Ela **não** deve ser usada para publicar na Google Play. Gere uma keystore definitiva,
> guarde-a em local seguro e faça backup (ou use o Play App Signing com uma chave de upload própria).

### Produção (recomendado)

1. Gere uma keystore de upload definitiva com senhas fortes e armazene-a fora do repositório.
2. Preencha `android/key.properties` localmente/na máquina de build (ou em secrets de CI).
3. Opcionalmente, inscreva o app no **Play App Signing** e use a chave de upload gerada pelo Play Console.
4. Sem `android/key.properties`, o build de release cai para a assinatura de debug (apenas para builds locais/CI, não publicável).

## 2. Gerar os artefatos

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=/home/gustavo/Android/Sdk

# Android App Bundle (formato exigido pela Play Store) — com R8 e shrink de recursos
flutter build appbundle --release
# saída: build/app/outputs/bundle/release/app-release.aab

# APK universal assinado (instalação direta / testes)
flutter build apk --release
# saída: build/app/outputs/flutter-apk/app-release.apk
```

## 3. Verificar a assinatura

```bash
# APK
$ANDROID_HOME/build-tools/37.0.0/apksigner verify --print-certs \
  build/app/outputs/flutter-apk/app-release.apk

# AAB
jarsigner -verify -verbose -certs build/app/outputs/bundle/release/app-release.aab | tail
```

## 4. R8 / ofuscação

O build de release está com `isMinifyEnabled = true` e `isShrinkResources = true`.
As regras ficam em `android/app/proguard-rules.pro` e preservam:

- `ai.espalha.elook.**` (Pigeon, Room, serviço VPN e regras do app);
- implementações de `RoomDatabase` geradas em tempo de compilação;
- `io.flutter.**` e `io.flutter.plugins.**`;
- `-dontwarn com.google.android.play.core.**` (deferred components não usados).

Após qualquer alteração nessas áreas (novas classes nativas, Pigeon, Room), gerar novamente o AAB/APK de release e testar a instalação em um dispositivo limpo (`adb install app-release.apk`) para garantir que o R8 não removeu nada necessário.

## 5. Checklist rápido antes de enviar à Play

- [ ] Keystore definitiva configurada (`android/key.properties`) e guardada com backup.
- [ ] `flutter analyze`, `flutter test`, `./gradlew testDebugUnitTest` e `connectedDebugAndroidTest` passando.
- [ ] `flutter build appbundle --release` concluído e AAB assinado verificado.
- [ ] Instalação do APK/AAB de release testada em aparelho físico (ativação, bloqueio, resolução, parada).
- [ ] `versionCode`/`versionName` atualizados em `pubspec.yaml`.
- [ ] Política de privacidade publicada em URL HTTPS e `docs/CHECKLIST_PLAY.md` revisado.
