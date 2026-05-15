echo "Updating all gradle deps to there latest version..."
echo "creating version catelog report"
./gradlew dependencyUpdates -Drevision=release
echo "updating deps"
./gradlew versionCatalogUpdate
echo "rebuilding the project"
./gradlew clean build
