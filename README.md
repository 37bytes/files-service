# files-service

## Релиз в Maven Central

1. Импорт GPG ключа. Создать файл
    maven_private.key с содержимым из Vault dev/maven_central/GPG_PRIVATE_KEY.
```bash
  gpg --import maven_private.key   
```

2. Настроить maven. Отредактировать ~/.m2/settings.xml 
Значения брать из Vault dev/maven_central

Логин должен идти по токену, поэтому использовать переменные MAVEN_TOKEN_*
Меняется токен в профиле, в веб версии https://central.sonatype.com заходить под логином и паролем из vault

```xml
<settings>
    <servers>
        <server>
            <id>central</id>
            <username>MAVEN_TOKEN_USERNAME</username>
            <password>MAVEN_TOKEN_PASSWORD</password>
        </server>
    </servers>
    <profiles>
        <profile>
            <id>gpg</id>
            <activation>
                <activeByDefault>false</activeByDefault>
            </activation>
            <properties>
                <gpg.keyname>GPG_KEYNAME</gpg.keyname>
                <gpg.passphrase>GPG_PASSPHRASE</gpg.passphrase>
            </properties>
        </profile>
    </profiles>
</settings>
```

3. В pom.xml обновить версию.

4. В IDE выбрать Maven профиль gpg и запустить сначала clean, после deploy

5. Для проверки зайти https://central.sonatype.com и в поиске вбить
   dev.b37.libs и найти артифакт и версию
   https://central.sonatype.com/publishing/deployments тут можно посмотреть статус публикации (логин и пароль в Vault)

В maven central появляется не сразу, синкается через некоторое время. Можно проверить поиском
