package com.lumen.launcher.mods

import com.lumen.launcher.db.Db
import com.lumen.launcher.db.ModGroup
import com.lumen.launcher.db.Queries
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.util.Log

/**
 * Группы модов и пользовательские наборы.
 *
 * Группа — именованый список файлов одной сборки, который включается и выключается пачкой.
 * Отдельная таблица, а не поле в `instance_mods`: список пользователя не должен исчезать при
 * переустановке мода, иначе группы превращаются в тихо гниющий список имён.
 *
 * Принцип, который стоит за [setGroupEnabled]: группа не запоминает «включён»/«выключен» как
 * факт, а задаёт его для файлов. Если файл попал в группу и группа выключена — файл снят с
 * регистрам. Это делает невозможным состояние «выключил группу, но три файла остались».
 */
class ModGroupService(
    private val db: Db? = null,
    private val mods: ModService? = null,
) {
    private val log = Log.get("ModGroupService")

    fun groups(instance: Instance): List<ModGroup> {
        val database = db ?: return emptyList()
        return runCatching { Queries.loadGroups(database, instance.id) }
            .onFailure { log.warn("Не удалось загрузить группы модов: {}", it.message) }
            .getOrDefault(emptyList())
    }

    fun create(instance: Instance, name: String): ModGroup? {
        val database = db ?: return null
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val id = runCatching { Queries.insertGroup(database, instance.id, trimmed) }
            .onFailure { log.warn("Не создана группа {}: {}", trimmed, it.message) }
            .getOrNull() ?: return null
        return ModGroup(id = id, instanceId = instance.id, name = trimmed)
    }

    fun delete(group: ModGroup) {
        val database = db ?: return
        runCatching { Queries.deleteGroup(database, group.id) }
            .onFailure { log.warn("Не удалена группа {}: {}", group.name, it.message) }
    }

    /** Добавить или убрать файл из группы. */
    fun setMember(group: ModGroup, fileName: String, member: Boolean) {
        val database = db ?: return
        runCatching { Queries.setGroupMember(database, group.id, fileName, member) }
            .onFailure { log.warn("Не удалось обновить состав группы {}: {}", group.name, it.message) }
    }

    /**
     * Включить или выключить группу пачкой.
     *
     * [enabled] применяется ко всем файлам группы, включая уже выключенные: выключение снимает
     * `mods` полностью, поэтому повторное включение возвращает именно состав группы, а не
     * «что найдено на диске».
     */
    suspend fun setGroupEnabled(instance: Instance, group: ModGroup, enabled: Boolean) {
        val service = mods ?: return
        group.files.forEach { fileName ->
            runCatching { service.setEnabledByName(instance, fileName, enabled) }
                .onFailure { log.warn("Не удалось {} {}: {}", if (enabled) "включить" else "выключить", fileName, it.message) }
        }
    }
}