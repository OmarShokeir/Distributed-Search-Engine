#!/bin/bash

PROJECT_DIR="/home/project/group-04"
LOCK_FILE="/tmp/websearch_crawler.lock"
LOG_FILE="$PROJECT_DIR/crawler_nightly.log"

exec 200>$LOCK_FILE
flock -n 200 || { echo "$(date): Crawler is already running. Aborting." >> $LOG_FILE; exit 1; }

cd $PROJECT_DIR || exit

echo "$(date): Starting nightly crawl..." >> $LOG_FILE

./gradlew runCrawler >> $LOG_FILE 2>&1

echo "$(date): Crawl finished." >> $LOG_FILE