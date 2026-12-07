# Reports available dependency updates and applies them to the version catalog.
# Review the diff before committing: pre-release versions are skipped, but major
# upgrades can still break the build.
echo "Creating dependency update report..."
./gradlew dependencyUpdates -Drevision=release
echo "Updating the version catalog..."
./gradlew versionCatalogUpdate
echo "Rebuilding the project..."
./gradlew clean build
