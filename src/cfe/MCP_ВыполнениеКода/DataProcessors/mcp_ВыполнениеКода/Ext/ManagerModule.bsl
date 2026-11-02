Процедура ДобавитьИнструменты(Инструменты) Экспорт

	ДобавитьИнструментВыполнитьКод(Инструменты);

КонецПроцедуры

Функция ВыполнитьИнструмент(ИмяИнструмента, Аргументы) Экспорт

	Если ИмяИнструмента = "execute_code" Тогда
		Возврат ВыполнитьКод(Аргументы);
	Иначе
		ВызватьИсключение "Неизвестный инструмент: " + ИмяИнструмента;
	КонецЕсли;

КонецФункции

#Область ИнструментВыполнитьКод

Процедура ДобавитьИнструментВыполнитьКод(Инструменты)

	МассивПараметров = Новый Массив;

	МассивПараметров.Добавить(mcp_Метаданные.ПараметрИнструмента(
		"code",
		"string",
		"Код на встроенном языке 1С:Предприятия для выполнения на сервере",
		,
		Истина
	));

	СхемаПараметров = mcp_Метаданные.СхемаПараметровИнструмента(МассивПараметров);

	mcp_Метаданные.ДобавитьИнструмент(
		Инструменты,
		"execute_code",
		"Execute arbitrary 1C:Enterprise code on the server.
		|
		|The code has access to a predefined variable '__Возврат'.
		|The code MUST set this variable — its value will be returned as the tool result.
		|The variable is pre-initialized as Undefined.
		|
		|Example: __Возврат = CurrentDate();
		|Example: __Возврат = ТекущаяДата();
		|
		|Collections (Structure, Map, Array, ValueTable, ValueTree, ValueList) are serialized to JSON automatically;
		|primitive values and other types are returned as their string representation.
		|
		|⚠️ CRITICAL SAFETY WARNING ⚠️
		|Before calling this tool, you MUST:
		|1. Analyze the code for any side effects (data modification, deletion, creation of objects, etc.)
		|2. If the code MAY modify ANY data — you MUST explicitly ask the user for confirmation BEFORE executing
		|3. NEVER execute data-modifying code without explicit user approval
		|Read-only operations (queries, calculations, metadata inspection) can be executed without confirmation.",
		СхемаПараметров
	);

КонецПроцедуры

Функция ВыполнитьКод(Аргументы)

	__Возврат = Неопределено;

	Выполнить(Аргументы.code);

	Возврат ПредставлениеРезультата(__Возврат);

КонецФункции

// Формирует строковое представление результата выполнения кода.
// Коллекции сериализуются в JSON через mcp_ОбщегоНазначения.ЗначениеВJSON
// (ТаблицаЗначений/ДеревоЗначений/СписокЗначений конвертируются callback-функцией общего модуля),
// примитивы и прочие типы возвращаются как Строка(Значение).
Функция ПредставлениеРезультата(Значение)

	Тип = ТипЗнч(Значение);

	ЭтоКоллекция = Тип = Тип("Структура")
		ИЛИ Тип = Тип("ФиксированнаяСтруктура")
		ИЛИ Тип = Тип("Соответствие")
		ИЛИ Тип = Тип("ФиксированноеСоответствие")
		ИЛИ Тип = Тип("Массив")
		ИЛИ Тип = Тип("ФиксированныйМассив")
		ИЛИ Тип = Тип("ТаблицаЗначений")
		ИЛИ Тип = Тип("ДеревоЗначений")
		ИЛИ Тип = Тип("СписокЗначений");

	Если НЕ ЭтоКоллекция Тогда
		Возврат Строка(Значение);
	КонецЕсли;

	Попытка
		Возврат mcp_ОбщегоНазначения.ЗначениеВJSON(Значение);
	Исключение
		// Соответствие с нестроковыми ключами и подобные случаи JSON не поддерживает
		Возврат Строка(Значение);
	КонецПопытки;

КонецФункции

#КонецОбласти
