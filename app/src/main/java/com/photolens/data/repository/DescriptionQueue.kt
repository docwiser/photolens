package com.photolens.data.repository

/**
 * Pure scheduling state for AI description work. No coroutines, no Android: [PhotoRepository]
 * drives it, so the ordering rules can be unit-tested.
 *
 * Priority, highest first:
 * 1. **Manual** — photos the user asked for. A single request goes to the front (newest first);
 *    a bulk request is appended in order. Manual work pre-empts automatic and classify work.
 * 2. **Auto** — photos on screen in an active gallery, in screen order. Photos whose automatic
 *    run was pre-empted come first, so the queue picks up where it left off.
 * 3. **Classify** — categorisation after a description, lowest priority.
 */
internal class DescriptionQueue {
    enum class Kind { MANUAL, AUTO, CLASSIFY }
    data class Task(val id: Long, val kind: Kind)

    private val manual = ArrayDeque<Long>()
    private val autoResume = ArrayDeque<Long>()
    private val classify = ArrayDeque<Long>()
    private val visible = LinkedHashMap<String, List<Long>>()
    private val activeGalleries = LinkedHashSet<String>()
    /** Photos the user cancelled this session; auto-describe leaves them alone. */
    private val autoSkip = HashSet<Long>()

    var running: Task? = null
        private set

    /**
     * Queues a user request. Returns true when the running task should be pre-empted to make room
     * (it is automatic or classify work for another photo).
     */
    @Synchronized
    fun addManual(id: Long, front: Boolean): Boolean {
        autoSkip.remove(id)
        autoResume.remove(id)
        val current = running
        if (current?.id == id && current.kind != Kind.CLASSIFY) {
            // Already being described: just promote it so it is treated as the user's request.
            running = current.copy(kind = Kind.MANUAL)
            return false
        }
        manual.remove(id)
        if (front) manual.addFirst(id) else manual.addLast(id)
        return current != null && current.kind != Kind.MANUAL
    }

    @Synchronized
    fun addClassify(id: Long) {
        if (id !in classify && !(running?.id == id && running?.kind == Kind.CLASSIFY)) classify.addLast(id)
    }

    /** Removes [id] everywhere. Returns true if it is the running description (the caller cancels it). */
    @Synchronized
    fun cancel(id: Long): Boolean {
        manual.remove(id)
        autoResume.remove(id)
        autoSkip.add(id)
        val current = running
        return current != null && current.id == id && current.kind != Kind.CLASSIFY
    }

    @Synchronized
    fun setVisible(gallery: String, ids: List<Long>) {
        if (ids.isEmpty()) visible.remove(gallery) else visible[gallery] = ids
    }

    @Synchronized
    fun setGalleryActive(gallery: String, active: Boolean) {
        if (active) activeGalleries.add(gallery) else activeGalleries.remove(gallery)
    }

    @Synchronized
    fun takeManual(): Task? = manual.removeFirstOrNull()?.let { Task(it, Kind.MANUAL).also { t -> running = t } }

    /** Photos eligible for auto-describe right now, best first. Empty while no gallery is on screen. */
    @Synchronized
    fun autoCandidates(): List<Long> {
        if (activeGalleries.isEmpty()) return emptyList()
        val onScreen = LinkedHashSet<Long>()
        activeGalleries.forEach { g -> visible[g]?.let(onScreen::addAll) }
        onScreen.removeAll(autoSkip)
        onScreen.removeAll(manual.toSet())
        val resumed = autoResume.filter { it in onScreen }
        return resumed + onScreen.filter { it !in resumed }
    }

    /**
     * Claims [id] for automatic work, if nothing more important arrived meanwhile and it is still a
     * candidate. Returns null otherwise; the caller should pick again.
     */
    @Synchronized
    fun claimAuto(id: Long): Task? {
        if (manual.isNotEmpty() || id !in autoCandidates()) return null
        autoResume.remove(id)
        return Task(id, Kind.AUTO).also { running = it }
    }

    @Synchronized
    fun takeClassify(): Task? = classify.removeFirstOrNull()?.let { Task(it, Kind.CLASSIFY).also { t -> running = t } }

    /** Ends the running task. A pre-empted task goes back to the front of its lane. */
    @Synchronized
    fun finish(preempted: Boolean) {
        val task = running ?: return
        running = null
        if (!preempted) return
        when (task.kind) {
            Kind.MANUAL -> if (task.id !in manual) manual.addFirst(task.id)
            Kind.AUTO -> if (task.id !in autoResume) autoResume.addFirst(task.id)
            Kind.CLASSIFY -> if (task.id !in classify) classify.addFirst(task.id)
        }
    }

    @Synchronized
    fun hasManual(): Boolean = manual.isNotEmpty()
}
