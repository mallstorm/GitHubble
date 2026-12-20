package app.githubble.mobile.locale;

import java.util.*;

/** Built-in English fallback for strings in the locale pack contract. */
final class InterfaceBaseStrings {
    static final Map<String,String> ENGLISH;
    static {
        Map<String,String> text=new LinkedHashMap<>();
        text.put("Главная","Home");
        text.put("Настройки","Settings");
        text.put("Интерфейс","Appearance");
        text.put("Язык приложения","App language");
        text.put("Скачать языки","Download languages");
        text.put("Доступно офлайн","Available offline");
        text.put("Встроенный","Built in");
        text.put("Нужно скачать","Download required");
        text.put("Выбранный язык","Current language");
        text.put("Каталог переводов","Translation catalogue");
        text.put("Обновить каталог","Refresh catalogue");
        text.put("Скачивание…","Downloading…");
        text.put("Языки скачаны","Languages downloaded");
        text.put("Не удалось скачать языковой пакет","Could not download the language pack");
        text.put("Не удалось обновить каталог","Could not refresh the catalogue");
        text.put("Язык не изменён","Language unchanged");
        text.put("Перевод интерфейса не меняет язык ответов агента","The app language does not change the agent’s reply language");
        text.put("Часть экранов пока использует базовый язык","Some screens still use the base language");
        text.put("Поиск","Search");
        text.put("Профиль","Profile");
        text.put("Репозитории","Repositories");
        text.put("Уведомления","Notifications");
        text.put("Избранное","Favourites");
        text.put("История","History");
        text.put("Проекты","Projects");
        text.put("Аккаунт и GitHub","Account and GitHub");
        text.put("Уведомления и фон","Notifications and background");
        text.put("Данные и безопасность","Data and security");
        text.put("Облако и синхронизация","Cloud and sync");
        text.put("Инструменты","Tools");
        text.put("Справка","Help");
        text.put("О приложении","About");
        text.put("Гостевой режим","Guest mode");
        text.put("Войдите, чтобы видеть свои репозитории","Sign in to see your repositories");
        text.put("Открыть профиль","Open profile");
        text.put("GitHub подключён","GitHub connected");
        text.put("Тема","Theme");
        text.put("Размер отображения","Display size");
        text.put("Светлая","Light");
        text.put("Тёмная","Dark");
        text.put("Системная","System");
        text.put("Обновить","Refresh");
        text.put("Назад","Back");
        text.put("Закрыть","Close");
        text.put("Отмена","Cancel");
        text.put("Сохранить","Save");
        text.put("Выбрать","Select");
        text.put("Скачать","Download");
        text.put("Готово","Done");
        text.put("Применить","Apply");
        text.put("Продолжить","Continue");
        text.put("Повторить","Retry");
        text.put("Ошибка","Error");
        text.put("Загрузка…","Loading…");
        text.put("Нет данных","No data");
        text.put("Ничего не найдено","No results");
        text.put("Войти","Sign in");
        text.put("Открыть","Open");
        text.put("Аккаунт","Account");
        text.put("Организации","Organisations");
        text.put("Релизы","Releases");
        text.put("Обсуждения","Discussions");
        text.put("Лента","Feed");
        text.put("Активность","Activity");
        text.put("Задачи","Issues");
        text.put("Запросы на слияние","Pull requests");
        text.put("Недавние репозитории","Recent repositories");
        text.put("Все разделы","All sections");
        text.put("Офлайн-кэш","Offline cache");
        text.put("Экспорт диагностики","Export diagnostics");
        text.put("Внешний вид","Appearance");
        text.put("Язык","Language");
        text.put("Выберите языки","Choose languages");
        text.put("Сохранённый пакет применяется без интернета","A saved language pack works offline");
        text.put("Некоторые языки не скачались","Some languages could not be downloaded");
        text.put("Загрузка не меняет выбранный язык","Downloading does not change your current language");
        ENGLISH=Collections.unmodifiableMap(text);
    }
    private InterfaceBaseStrings() {}
}
