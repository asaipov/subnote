cmake_minimum_required(VERSION 3.24)
project(SubnoteTranslation LANGUAGES C CXX)
include(../opus.cmake)
install(TARGETS SubnoteOpus RUNTIME DESTINATION bin COMPONENT Translation)
