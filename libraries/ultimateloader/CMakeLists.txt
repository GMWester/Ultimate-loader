# Ultimate Loader is developed on another branch of this repository. README.md here says which commit this build is from.
set(Launcher_ULTIMATE_LOADER_JAR "${CMAKE_CURRENT_SOURCE_DIR}/UltimateLoader.jar" CACHE FILEPATH "The Ultimate Loader file to ship.")

configure_file("${Launcher_ULTIMATE_LOADER_JAR}" "${CMAKE_JAVA_TARGET_OUTPUT_DIR}/UltimateLoader.jar" COPYONLY)
install(FILES "${CMAKE_JAVA_TARGET_OUTPUT_DIR}/UltimateLoader.jar" DESTINATION "${JARS_DEST_DIR}")
