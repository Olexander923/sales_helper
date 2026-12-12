package com.shadrin.sales_helper.admin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Default advertiser-facing criteria for print magazines and industry portals.
 */
final class MarketFactsDefaults {

    private MarketFactsDefaults() {
    }

    static final String TYPE_MAGAZINE = "magazine";
    static final String TYPE_PORTAL = "portal";

    static Map<String, List<MarketFactsDocument.CriterionDto>> criteriaByType() {
        Map<String, List<MarketFactsDocument.CriterionDto>> map = new LinkedHashMap<>();
        map.put(TYPE_MAGAZINE, magazine());
        map.put(TYPE_PORTAL, portal());
        return map;
    }

    static List<String> flatKeys() {
        return Stream.concat(magazine().stream(), portal().stream())
                .map(MarketFactsDocument.CriterionDto::key)
                .distinct()
                .toList();
    }

    static List<MarketFactsDocument.CriterionDto> magazine() {
        return List.of(
                c("circulation", "Тираж / количество экземпляров"),
                c("audience", "Целевая аудитория читателей"),
                c("regions", "Регионы распространения"),
                c("events", "Выставки и конференции (участие / раздача)"),
                c("topics", "Тематики / отрасли, которые освещает"),
                c("adOpportunities", "Рекламные возможности (форматы размещения)"),
                c("frequency", "Периодичность выхода"),
                c("distributionChannels", "Каналы дистрибуции (подписка, розница, B2B)"),
                c("readership", "Читательская аудитория (если отличается от тиража)"),
                c("adPricing", "Прайс / стоимость рекламных размещений"),
                c("usp", "Сильные стороны / УТП для рекламодателя")
        );
    }

    static List<MarketFactsDocument.CriterionDto> portal() {
        return List.of(
                c("monthlyVisitors", "Посетители в месяц"),
                c("uniqueVisitors", "Уникальные посетители"),
                c("pageviews", "Просмотры страниц (pageviews)"),
                c("audienceAge", "Возраст аудитории"),
                c("visitDays", "В какие дни заходят"),
                c("visitHours", "В какие часы заходят"),
                c("adFormats", "Рекламные форматы (статьи, баннеры, новости и т.д.)"),
                c("avgTimeOnSite", "Среднее время на сайте"),
                c("bounceRate", "Показатель отказов"),
                c("geoAudience", "География аудитории"),
                c("audienceRoles", "Должности / доля ЛПР (B2B-качество аудитории)"),
                c("industryTopics", "Отрасли / тематики портала"),
                c("newsletterSubscribers", "Подписчики рассылки"),
                c("socialReach", "Охват в соцсетях"),
                c("trafficSources", "Источники трафика"),
                c("adPricing", "Прайс / CPM·CPC / пакеты"),
                c("usp", "Сильные стороны / УТП для рекламодателя")
        );
    }

    private static MarketFactsDocument.CriterionDto c(String key, String label) {
        return new MarketFactsDocument.CriterionDto(key, label);
    }
}
