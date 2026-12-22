/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Paths of modules become the names a 1C developer uses. */
public class ModuleNamesTest
{
    private RussianTexts russian;

    private ModuleNames names;

    @Before
    public void setUp()
    {
        russian = new RussianTexts();
        names = new ModuleNames();
    }

    @After
    public void tearDown()
    {
        russian.close();
    }

    @Test
    public void commonObjectsHaveOneModule()
    {
        check("src/CommonModules/ЗаказыСервер/Module.bsl", "Общий модуль ЗаказыСервер");
        check("src/CommonForms/Выбор/Module.bsl", "Общая форма Выбор");
        check("src/CommonCommands/Печать/CommandModule.bsl", "Общая команда Печать");
    }

    @Test
    public void objectsNameTheirModule()
    {
        check("src/Documents/Заказ/ObjectModule.bsl", "Документ Заказ, модуль объекта");
        check("src/Catalogs/Товары/ManagerModule.bsl", "Справочник Товары, модуль менеджера");
        check("src/InformationRegisters/Цены/RecordSetModule.bsl",
            "Регистр сведений Цены, модуль набора записей");
        check("src/Constants/Валюта/ValueManagerModule.bsl", "Константа Валюта, модуль менеджера значения");
    }

    @Test
    public void nestedFormsAndCommandsNameTheirObject()
    {
        check("src/Catalogs/Товары/Forms/ФормаЭлемента/Module.bsl", "Справочник Товары, форма ФормаЭлемента");
        check("src/Documents/Заказ/Commands/Провести/CommandModule.bsl", "Документ Заказ, команда Провести");
        check("src/CalculationRegisters/Начисления/Recalculations/Премия/RecordSetModule.bsl",
            "Регистр расчёта Начисления, перерасчёт Премия, модуль набора записей");
        check("src/ExternalDataSources/Сайт/Tables/Клиенты/ManagerModule.bsl",
            "Внешний источник данных Сайт, таблица Клиенты, модуль менеджера");
        check("src/ExternalDataSources/Сайт/Tables/Клиенты/Forms/Список/Module.bsl",
            "Внешний источник данных Сайт, таблица Клиенты, форма Список");
        check("src/ExternalDataSources/Куб/Cubes/Продажи/DimensionTables/Дата/ObjectModule.bsl",
            "Внешний источник данных Куб, куб Продажи, таблица измерения Дата, модуль объекта");
    }

    @Test
    public void everyKindOfObjectIsKnown()
    {
        String[][] kinds = { { "DocumentJournals", "Журнал документов" }, { "Enums", "Перечисление" },
            { "Reports", "Отчёт" }, { "DataProcessors", "Обработка" }, { "ExternalReports", "Внешний отчёт" },
            { "ExternalDataProcessors", "Внешняя обработка" },
            { "ChartsOfCharacteristicTypes", "План видов характеристик" }, { "ChartsOfAccounts", "План счетов" },
            { "ChartsOfCalculationTypes", "План видов расчёта" }, { "BusinessProcesses", "Бизнес-процесс" },
            { "Tasks", "Задача" }, { "ExchangePlans", "План обмена" }, { "FilterCriteria", "Критерий отбора" },
            { "SettingsStorages", "Хранилище настроек" }, { "AccumulationRegisters", "Регистр накопления" },
            { "AccountingRegisters", "Регистр бухгалтерии" }, { "Sequences", "Последовательность" } };
        for (String[] kind : kinds)
        {
            check("src/" + kind[0] + "/Имя/ManagerModule.bsl", kind[1] + " Имя, модуль менеджера");
        }
        String[][] services = { { "HTTPServices", "HTTP-сервис" }, { "WebServices", "Веб-сервис" },
            { "IntegrationServices", "Сервис интеграции" }, { "WebSocketClients", "WebSocket-клиент" },
            { "Bots", "Бот" } };
        for (String[] service : services)
        {
            check("src/" + service[0] + "/Имя/Module.bsl", service[1] + " Имя");
        }
    }

    @Test
    public void modulesOfTheConfigurationHaveTheirOwnNames()
    {
        check("src/Configuration/ManagedApplicationModule.bsl", "Модуль управляемого приложения");
        check("src/Configuration/OrdinaryApplicationModule.bsl", "Модуль обычного приложения");
        check("src/Configuration/SessionModule.bsl", "Модуль сеанса");
        check("src/Configuration/ExternalConnectionModule.bsl", "Модуль внешнего соединения");
    }

    @Test
    public void theProjectMayLieInAFolder()
    {
        check("trade/src/CommonModules/Склад/Module.bsl", "Общий модуль Склад");
    }

    @Test
    public void unknownPathsStayAsTheyAre()
    {
        for (String path : new String[] { "tools/Сборка.os", "src/Unknown/Имя/Module.bsl",
            "src/Catalogs/Товары/Templates/Макет/Template.txt", "src/Catalogs/Товары/Forms/Module.bsl",
            "src/Configuration/Configuration.mdo", "Module.bsl", "src" })
        {
            check(path, path);
        }
    }

    private void check(String path, String expected)
    {
        assertEquals(expected, names.of(path));
    }
}
