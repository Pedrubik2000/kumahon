package chimahon.anki

sealed interface AnkiMediaWarning {
    data object SceneGenerationFailed : AnkiMediaWarning
    data object AnimatedStorageFailed : AnkiMediaWarning
    data object StillStorageFailed : AnkiMediaWarning
}
