# SQLite from its amalgamation, as a static library that COLMAP's find_package(SQLite3) finds.
cmake_minimum_required(VERSION 3.22)
project(sqlite3 C)

set(SQLITE_SOURCE "" CACHE PATH "The unpacked SQLite amalgamation")
add_library(sqlite3 STATIC ${SQLITE_SOURCE}/sqlite3.c)
target_compile_definitions(sqlite3 PRIVATE SQLITE_THREADSAFE=1 SQLITE_OMIT_LOAD_EXTENSION SQLITE_DQS=0)
install(TARGETS sqlite3 ARCHIVE DESTINATION lib)
install(FILES ${SQLITE_SOURCE}/sqlite3.h ${SQLITE_SOURCE}/sqlite3ext.h DESTINATION include)
