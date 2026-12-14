package com.shadrin.sales_helper.admin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Seed catalog for desktop «Выбрать шаблон» — same cards as admin «Наши проекты».
 */
final class ProjectTemplates {

    private ProjectTemplates() {
    }

    static List<MarketFactsDocument.FactCardDto> defaults() {
        return List.of(
                magazine(
                        "proj-mining",
                        "Добывающая промышленность",
                        List.of("добывающ", "горн", "рудник", "карьер", "угол", "металл"),
                        "Отраслевой журнал о добыче твёрдых полезных ископаемых: аудитория — ЛПР горнодобывающих предприятий.",
                        "РФ и СНГ, фокус на регионах добычи",
                        "Горная добыча, оборудование, безопасность, логистика"
                ),
                magazine(
                        "proj-grader",
                        "Грейдер",
                        List.of("грейдер", "дорожн", "строительн техник", "спецтехник"),
                        "Издание о дорожно-строительной технике и инфраструктуре. Аудитория — подрядчики и дилеры техники.",
                        "РФ, ключевые регионы дорожного строительства",
                        "Дороги, спецтехника, тендеры, сервисы"
                ),
                magazine(
                        "proj-forest",
                        "Лесной комплекс",
                        List.of("лесн", "деревообработ", "лесозаготов", "целлюлоз"),
                        "Журнал лесной и деревообрабатывающей отрасли. ЛПР комбинатов и поставщиков оборудования.",
                        "Лесные регионы РФ",
                        "Лесозаготовка, деревообработка, биоэнергетика"
                ),
                portal(
                        "proj-prom-pages",
                        "Промышленные страницы",
                        List.of("промышленн страниц", "b2b", "каталог", "промышленн портал"),
                        "B2B-площадка / каталог промышленных компаний и размещений для рекламодателей.",
                        "РФ",
                        "Промышленность, каталоги, лидогенерация"
                ),
                portal(
                        "proj-dprom",
                        "dprom.online",
                        List.of("dprom", "дпром", "добывающ портал"),
                        "Отраслевой портал добывающей промышленности: новости, статьи, рекламные форматы.",
                        "РФ + СНГ",
                        "Добыча, горное оборудование, выставки"
                ),
                portal(
                        "proj-nprom",
                        "nprom.online",
                        List.of("nprom", "нпром", "нефтегаз портал"),
                        "Портал нефтегазовой и смежной промышленности: контент и реклама для ЛПР отрасли.",
                        "РФ",
                        "Нефтегаз, переработка, сервис"
                ),
                portal(
                        "proj-igrader",
                        "igrader.ru",
                        List.of("igrader", "айгрейдер", "грейдер портал"),
                        "Онлайн-медиа о дорожной технике и инфраструктуре (цифровой контур бренда «Грейдер»).",
                        "РФ",
                        "Дорожная техника, инфраструктура"
                ),
                portal(
                        "proj-forestcomplex",
                        "forestcomplex.ru",
                        List.of("forestcomplex", "лесной комплекс портал", "лес портал"),
                        "Портал лесного комплекса: новости отрасли и digital-размещения.",
                        "РФ",
                        "Лес, деревообработка, логистика"
                ),
                magazine(
                        "proj-oilgas",
                        "Нефтегазовая промышленность",
                        List.of("нефтегаз", "нефть", "газ", "скважин", "upstream", "downstream"),
                        "Журнал нефтегазового сектора. Аудитория — инженеры и закупщики НГК.",
                        "Нефтегазовые регионы РФ",
                        "Добыча, транспорт, переработка УВС"
                ),
                magazine(
                        "proj-mining-ca",
                        "Добывающая промышленность. Центральная Азия",
                        List.of("центральн ази", "казахстан", "узбекистан", "кыргызстан", "таджикистан", "туркменистан"),
                        "Региональная линейка издания для рынков Центральной Азии. Учитывать валюту, логистику и локальных ЛПР.",
                        "Казахстан, Узбекистан, Кыргызстан, Таджикистан, Туркменистан",
                        "Добыча в ЦА, импорт оборудования, локализация"
                )
        );
    }

    private static MarketFactsDocument.FactCardDto magazine(
            String id,
            String name,
            List<String> keywords,
            String summary,
            String regions,
            String topics
    ) {
        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("audience", "ЛПР и специалисты отрасли; закупщики и маркетологи рекламодателей");
        facts.put("regions", regions);
        facts.put("topics", topics);
        facts.put("adOpportunities", "Полоса, разворот, спецпроект, вклейка, digital-пакет");
        facts.put("frequency", "По графику издания — уточнять в медиаките");
        facts.put("usp", "Отраслевой контекст: опирайся на факты карточки, не выдумывай цифры");
        facts.put("circulation", "Уточнять в актуальном медиаките");
        facts.put("adPricing", "Прайс в коммерческом предложении");
        return new MarketFactsDocument.FactCardDto(
                id,
                name,
                MarketFactsDefaults.TYPE_MAGAZINE,
                keywords,
                summary,
                emptyLinks(),
                List.of(),
                facts,
                summary
        );
    }

    private static MarketFactsDocument.FactCardDto portal(
            String id,
            String name,
            List<String> keywords,
            String summary,
            String geo,
            String topics
    ) {
        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("geoAudience", geo);
        facts.put("industryTopics", topics);
        facts.put("adFormats", "Статьи, баннеры, новости, спецпроекты, рассылка");
        facts.put("audienceRoles", "ЛПР и специалисты B2B");
        facts.put("usp", "Digital-контур проекта: быстрый запуск и измеримый охват");
        facts.put("adPricing", "Прайс / пакеты — по медиакиту");
        facts.put("monthlyVisitors", "Уточнять в актуальной статистике");
        return new MarketFactsDocument.FactCardDto(
                id,
                name,
                MarketFactsDefaults.TYPE_PORTAL,
                keywords,
                summary,
                emptyLinks(name.endsWith(".ru") || name.endsWith(".online") ? "https://" + name : ""),
                List.of(),
                facts,
                summary
        );
    }

    private static MarketFactsDocument.LinkSetDto emptyLinks() {
        return emptyLinks("");
    }

    private static MarketFactsDocument.LinkSetDto emptyLinks(String website) {
        return new MarketFactsDocument.LinkSetDto(website, "", "", List.of());
    }
}
