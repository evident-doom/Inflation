package inflation.ecology

/**
 * For tests of bands on a fresh world: places its people now ([HexGroups.startPeople]), as a world run on does once its
 * land's year is known ([HexGroups.peopleDue]); placed by game and roots alone, as the land has made no mast or seed yet.
 */
internal fun HexSim.withPeople() = also { if (it.groups.peopleDue) it.groups.startPeople() }
