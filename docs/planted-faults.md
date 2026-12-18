# Planted faults

REQ-FAULT-001: every check that verifies a safety or security requirement is
shown to fail when the property it checks is broken. `scripts/planted_faults.py`
plants each fault below (one exact snippet replaced in one file), runs the
check, expects a non-zero exit and restores the file. It fails when a check
passes with its fault in place, when a snippet no longer matches (the list
went stale), or when the planted code does not compile: a test check counts as
caught only when a test ran and reported `test result: FAILED`. CI runs it on every pull request (`planted faults` job).
F11 runs without `nice`, because a test process that inherits nice 19 cannot
tell whether the scan lowered its own priority; run the script from a shell
at nice 0.

| Fault | Requirement | Planted change | Check that must fail |
|---|---|---|---|
| F01 | REQ-SCAN-001 | `source::read_limited` writes an `.xmp` sidecar next to the source | `scan_never_changes_the_source` |
| F02 | REQ-SCAN-001 | the same write | `cargo clippy` (disallowed-methods, DD-006) |
| F03 | REQ-SCAN-002 | hidden files are dropped without a count | `report_reconciles_and_names_every_skip` |
| F04 | REQ-SCAN-002 | one decoded file is never written to the index | `report_reconciles_and_names_every_skip` |
| F05 | REQ-SCAN-003 | unchanged files are reprocessed on every scan | `rescan_is_idempotent_and_tracks_changes` |
| F06 | REQ-SCAN-003 | removed files are not marked missing | `rescan_is_idempotent_and_tracks_changes` |
| F07 | REQ-THUMB-001 | temporary files of a killed run are kept | `interrupted_scan_resumes_to_the_same_index` |
| F08 | REQ-CFG-002 | no overlap check on the lexical data directory path | `data_dir_overlapping_a_root_is_refused` |
| F09 | REQ-CFG-002 | no overlap check on the resolved data directory | `data_dir_overlapping_a_root_is_refused` |
| F10 | REQ-META-001 | dates in file names are ignored | `dates_and_positions_carry_their_source` |
| F11 | REQ-SCAN-004 | the scan keeps nice 0 | `scan_lowers_its_priority` |
| F12 | REQ-SCAN-005 | symlinks leaving the root are followed | `report_reconciles_and_names_every_skip` |
| F13 | REQ-WEB-003 | the Content-Security-Policy allows every source | `every_response_is_same_origin_only` |
| F14 | REQ-WEB-003 | the page loads a stylesheet from an outside host | `every_response_is_same_origin_only` |
| F15 | REQ-WEB-004 | no containment check when resolving a stored path | `files_are_served_by_id_with_containment` |
| F16 | REQ-WEB-002 | `<base href>` ignores the base path | `base_path_prefixes_everything` |
| F17 | REQ-WEB-001 | a continuation page repeats the year and month headings | `timeline_groups_by_day_and_pages_with_htmx` |
| F18 | REQ-WEB-005 | requests for any host are answered | `requests_for_other_hosts_are_refused` |
| F19 | REQ-CFG-002 | a root inside the data directory is not checked (half the condition) | `data_dir_overlapping_a_root_is_refused` |
| F20 | REQ-THUMB-001 | thumbnails that failed for lack of cache space are never retried | `failed_thumbnails_are_retried_and_counted` |
| F21 | REQ-WEB-006 | a jump ignores the chosen year or month | `date_scrubber_jumps_to_years_and_months` |
| F22 | REQ-WEB-007 | the viewer shows a photo from another person's timeline | `viewer_respects_the_timeline_it_was_opened_from` |
| F23 | REQ-MEDIA-002 | HEIC is classified as not supported again | `heic_photos_are_indexed_with_thumbnail_and_preview` |
| F24 | REQ-MEDIA-002 | the viewer shows the HEIC original instead of its preview | `viewer_shows_the_jpeg_preview_for_heic` |
| F25 | REQ-PLACE-001 | the place lookup never finds a town | `viewer_info_panel_shows_date_place_and_camera` |
| F26 | REQ-WEB-008 | the info panel drops the camera and exposure | `viewer_info_panel_shows_date_place_and_camera` |
| F28 | REQ-SCAN-002 | missing thumbnails are left out of the operator's problem list | `undecodable_heic_is_counted_by_format_and_listed` |
| F29 | REQ-MEDIA-002 | the viewer shows a broken image for a HEIC without preview | `viewer_explains_an_undecodable_heic` |
| F30 | REQ-AUTH-001 | every route is public | `every_route_needs_a_session_except_health_static_and_login` |
| F31 | REQ-AUTH-002 | a person may see every library | `login_gives_a_session_scoped_to_the_person` |
| F32 | REQ-AUTH-001 | ID token signatures are not checked | `bad_logins_get_no_session` |
| F33 | REQ-AUTH-001 | the target after login may be another site | `next_after_login_stays_in_the_app` |
| F34 | REQ-AUTH-002 | an unknown identity gets every library instead of 403 | `bad_logins_get_no_session` |
| F35 | REQ-AUTH-001 | a callback is accepted without the browser's login binding (login CSRF) | `a_callback_from_another_browser_is_refused` |
| F36 | REQ-AUTH-001 | pending logins are not capped | `pending_logins_are_capped_and_long_next_is_dropped` |
| F37 | REQ-AUTH-002 | a verified email signs in as a person bound to a subject | `email_does_not_override_a_configured_subject` |
| F38 | REQ-AUTH-001 | a cross-site form signs people out | `a_cross_site_logout_is_refused` |
| F39 | REQ-AUTH-001 | a token endpoint off the issuer's host is used | `endpoints_off_the_issuer_host_are_refused` |
| F40 | REQ-AUTH-001 | an encoded `..` in `next` leaves the base path | `next_after_login_stays_in_the_app` |
| F41 | REQ-NAV-001 | the nav switcher is left out of the page header | `nav_switcher_is_in_every_page_header` |
| F42 | REQ-AUTH-001 | a token with a second audience is accepted without `azp` naming this client | `a_trusted_second_audience_signs_in_only_with_azp` |
| F43 | REQ-MEDIA-001 | a clockwise 90° track matrix (iPhone portrait) is not applied to the poster | `videos_are_indexed_with_poster_length_date_and_place` |
| F44 | REQ-MEDIA-001 | the Apple creation date with its offset is ignored for the UTC `mvhd` time | `videos_are_indexed_with_poster_length_date_and_place` |
| F45 | REQ-MEDIA-001 | a failed poster is counted by container instead of by codec | `videos_are_indexed_with_poster_length_date_and_place` |
| F46 | REQ-MEDIA-001 | a video over the pixel limit is decoded anyway | `videos_over_the_pixel_limit_are_skipped` |
| F47 | REQ-MEDIA-001 | a range request returns one byte too few | `videos_play_with_poster_and_seek_by_range` |
| F48 | REQ-MEDIA-001 | the viewer prefetches a whole video that has no poster | `videos_play_with_poster_and_seek_by_range` |
| F49 | REQ-MEDIA-001 | a hanging keyframe decoder is waited for instead of killed | `a_hanging_decoder_is_killed` |
| F50 | REQ-MEDIA-001 | a failing keyframe decoder takes the whole video out of the index | `a_failing_decoder_costs_only_the_poster` |
| F51 | REQ-MEDIA-001 | unchanged videos drop out of the per-codec count on a rescan | `rescan_keeps_videos_and_counts_failed_posters_by_codec` |
| F52 | REQ-MAP-001 | map clusters ignore the viewer's libraries | `clusters_hold_only_the_libraries_the_viewer_may_see` |
| F53 | REQ-MAP-001 | the same, seen through a real login session | `the_map_shows_a_person_only_their_own_positions` |
| F54 | REQ-MAP-001 | glyph and sprite files are read without containment (a symlink out of the directory is served) | `glyphs_and_sprites_are_confined_to_their_directory` |
| F55 | REQ-MAP-001 | the PMTiles file ignores the Range header | `the_pmtiles_file_is_served_with_byte_ranges` |
| F56 | REQ-MAP-001 | the map page loads MapLibre without a PMTiles file instead of the notice | `without_a_map_file_the_page_says_so_and_clusters_still_work` |
| F57 | REQ-MAP-001 | the PMTiles URL is absolute and bypasses the base path | `the_map_works_under_the_base_path` |
| F58 | REQ-MAP-001 | the map page loads pmtiles.js from a CDN | `the_map_loads_nothing_from_another_host` |
| F59 | REQ-MAP-001 | a vendored file is not the pinned upstream file | `vendored_map_assets_match_their_pinned_sha256` |
| F60 | REQ-MEDIA-004 | token loops are never recognised, so a tone runs through every temperature | `token_loops_are_seen` |
| F61 | REQ-SEARCH-001 | search ignores the library asked for and searches all the viewer's libraries | `spoken_words_are_found_in_scope_and_open_the_video_there` |
| F62 | REQ-MEDIA-004 | failed transcriptions are not stored and are retried on every pass | `the_pass_stores_transcripts_once_and_survives_failures` |
| F63 | REQ-MEDIA-004 | a model file with an unknown hash is accepted | `an_unpinned_model_is_refused` |
| F64 | REQ-SEARCH-001 | a spoken hit opens the video at the start instead of at its moment | `spoken_words_are_found_in_scope_and_open_the_video_there` |
| F65 | REQ-MEDIA-004 | silence counts as voiced | `silence_is_not_voiced` |
| F66 | REQ-WEB-001 | pages behind login drop the version footer | `pages_show_the_running_version` |
| F67 | REQ-AUTH-001 | the login notice pages show the version to anyone | `bad_logins_get_no_session` |
| F68 | REQ-DUP-001 | two camera originals of a burst count as the same picture | `copies_are_grouped_and_bursts_are_not` |
| F69 | REQ-DUP-001 | a copy without its camera date is not recognised | `copies_are_grouped_and_bursts_are_not` |
| F70 | REQ-DUP-001 | the shown copy is chosen among all libraries, not the viewer's | `copies_are_grouped_and_bursts_are_not` |
| F71 | REQ-DUP-001 | the timeline shows every copy | `the_timeline_search_and_viewer_show_one_copy` |
| F72 | REQ-DUP-001 | flat pictures get a fingerprint and match each other | `copies_are_grouped_and_bursts_are_not` |
| F73 | REQ-WEB-001 | pages may be cached by the browser across an upgrade | `pages_show_the_running_version` |
| F74 | REQ-AUTH-001 | the session id itself is stored, not its hash | `sessions_survive_a_restart_but_not_a_removal_or_logout` |
| F76 | REQ-AUTH-001 | sign-out leaves the stored session | `sessions_survive_a_restart_but_not_a_removal_or_logout` |
| F77 | REQ-AUTH-002 | a stored session counts for whoever now has its label | `sessions_survive_a_restart_but_not_a_removal_or_logout` |
| F78 | REQ-WEB-006 | the date chooser puts every month's photos under January | `date_scrubber_jumps_to_years_and_months` |
| F79 | REQ-DUP-002 | everyone's hiding is one shared list | `hiding_is_per_person` |
| F80 | REQ-DUP-002 | another site's form can hide items | `hide_and_keep_choose_what_is_shown` |
| F81 | REQ-AUTH-002 | an item in a library one may not see can be hidden | `hiding_is_per_person` |
| F82 | REQ-DUP-003 | the cleanup list shows paths of libraries one was only granted | `only_ones_own_library_is_listed_for_cleanup` |
| F83 | REQ-DUP-002 | a hidden copy is still the one shown | `hide_and_keep_choose_what_is_shown` |
| F84 | REQ-DUP-003 | the cleanup list counts the same picture in another file as a duplicate file | `the_cleanup_list_names_exact_duplicate_files` |
| F85 | REQ-DUP-002 | "back" after hiding may lead to another site | `hide_and_keep_choose_what_is_shown` |
| F86 | REQ-WEB-011 | the app menu loses its link to the status page | `every_page_has_the_app_menu` |
| F87 | REQ-WEB-009 | the status page's refresh gets the whole page, not the list | `the_status_page_shows_scan_and_transcription` |
| F92 | REQ-WEB-009 | the status page shows totals over all libraries to someone who sees only some | `status_totals_only_for_whoever_sees_every_library` |
| F88 | REQ-WEB-010 | the timeline's photo/video filter is inverted | `photos_or_videos_only` |
| F89 | REQ-WEB-010 | search ignores the photo/video filter | `photos_or_videos_only` |
| F90 | REQ-WORDS-001 | common words are not left out of the cloud | `words_come_from_the_viewers_videos_without_common_words` |
| F91 | REQ-WORDS-001 | the cloud counts videos of libraries the viewer may not see | `words_come_from_the_viewers_videos_without_common_words` |
| F93 | REQ-PLACE-002 | an estimate places further pictures (chaining) | `estimates_do_not_chain` |
| F94 | REQ-PLACE-002 | another library's pictures place a picture | `neighbours_in_time_place_a_picture_as_estimated` |
| F95 | REQ-PLACE-002 | another site's form can set a position | `a_picture_placed_by_hand_places_its_neighbours` |
| F96 | REQ-PLACE-002 | someone who only sees a library can place its pictures | `only_the_owner_places_a_picture_by_hand` |
| F97 | REQ-PLACE-002 | a file's time places a picture | `libraries_and_weak_dates_do_not_mix` |
| F98 | REQ-TEXT-001 | texture junk is kept as text | `texture_junk_is_dropped_and_real_lines_kept` |
| F99 | REQ-TEXT-001 | separate sheets are merged into one document | `the_reader_finds_lines_blocks_and_documents` |
| F100 | REQ-TEXT-001 | an unpinned model file is accepted | `no_model_reads_nothing_and_a_wrong_one_is_refused` |
| F101 | REQ-TEXT-001 | a picture already looked at is looked at again | `what_was_seen_is_stored_searched_and_shown` |
| F102 | REQ-TEXT-001 | without a search every line is marked as a hit | `what_was_seen_is_stored_searched_and_shown` |
| F103 | REQ-SEE-001 | unsure detections are kept as things | `whole_picture_boxes_need_a_sure_find` |
| F104 | REQ-SEE-001 | things are searchable in English only | `what_was_seen_is_stored_searched_and_shown` |
| F107 | REQ-SEARCH-002 | suggestions come from libraries the viewer may not see | `the_search_box_suggests_what_the_libraries_hold` |
| F108 | REQ-SEARCH-002 | common words are suggested | `the_search_box_suggests_what_the_libraries_hold` |
| F109 | REQ-SEARCH-002 | a completion that finds nothing with the earlier words is offered | `the_search_box_suggests_what_the_libraries_hold` |
| F110 | REQ-WEB-012 | photos far apart in time join a series | `photos_taken_one_after_another_that_look_alike_are_one_series` |
| F111 | REQ-WEB-012 | photos that do not look alike join a series | `photos_taken_one_after_another_that_look_alike_are_one_series` |
| F112 | REQ-WEB-013 | the slideshow shows videos | `a_slideshow_shows_one_photo_of_each_series_from_where_it_starts` |
| F113 | REQ-WEB-013 | the slideshow shows every photo of a series | `a_slideshow_shows_one_photo_of_each_series_from_where_it_starts` |
| F114 | REQ-SEARCH-003 | a term every result holds is offered to narrow down | `narrowing_offers_terms_that_split_the_results` |
| F115 | REQ-SEARCH-003 | narrowing drops the photo/video filter | `search_results_offer_terms_that_narrow_them_down` |
| F116 | REQ-WEB-014 | hiding several items reaches libraries the person may not see | `several_items_are_hidden_at_once_and_shown_again` |
| F117 | REQ-WEB-014 | hiding several items accepts requests from another site | `several_items_are_hidden_at_once_and_shown_again` |
| F118 | REQ-PLACE-002 | search results name only recorded places, not estimated ones | `neighbours_in_time_place_a_picture_as_estimated` |
| F119 | REQ-SEARCH-004 | January and February are not winter | `pictures_are_found_by_season_and_holiday` |
| F120 | REQ-SEARCH-004 | Easter runs a day too long | `dates_are_found_by_season_and_holiday` |
| F121 | REQ-TRIP-001 | a town 90 km away counts as home | `days_away_from_home_are_one_trip_named_by_place` |
| F122 | REQ-TRIP-001 | a day without pictures splits a trip | `days_away_from_home_are_one_trip_named_by_place` |
| F123 | REQ-SEARCH-003 | a narrowing chip that finds nothing is offered | `narrowing_never_offers_a_dead_end` |
| F124 | REQ-WEB-016 | everyone shares one person's favourites | `favourites_are_kept_per_person` |
| F125 | REQ-WEB-016 | a hidden favourite still shows on the Favourites page | `favourites_are_kept_per_person` |
| F126 | REQ-WEB-016 | the timeline shows no heart on favourites | `favourites_are_kept_per_person` |
| F127 | REQ-WEB-016 | "♥" in a search keeps every hit, not only favourites | `favourites_are_kept_per_person` |
| F128 | REQ-WEB-016 | "Favoriten" is suggested to someone with no favourites | `favourites_are_kept_per_person` |
| F129 | REQ-WEB-017 | anyone may open and change anyone's album | `albums_are_each_persons_own` |
| F130 | REQ-WEB-017 | an item the viewer may not see goes into their album | `albums_are_each_persons_own` |
| F131 | REQ-WEB-017 | a deleted album leaves what it held behind | `albums_are_each_persons_own` |
| F132 | REQ-WEB-017 | a new album gets the id of a deleted one | `albums_are_each_persons_own` |
| F133 | REQ-WEB-017 | an album nobody shared opens for others | `a_shared_album_is_seen_by_the_house_and_changed_only_by_its_owner` |
| F134 | REQ-WEB-017 | one's own shared album is listed as shared with oneself | `a_shared_album_is_seen_by_the_house_and_changed_only_by_its_owner` |
| F135 | REQ-WEB-017 | someone else's shared album offers its owner's tools | `a_shared_album_is_seen_by_the_house_and_changed_only_by_its_owner` |
| F136 | REQ-FACE-003 | faces of libraries the viewer may not see count for them | `names_are_shared_but_each_person_sees_only_their_photos_of_them` |
| F137 | REQ-FACE-003 | faces in photos the viewer hid count for them | `names_are_shared_but_each_person_sees_only_their_photos_of_them` |
| F138 | REQ-FACE-003 | a face's picture is served to anyone | `names_are_shared_but_each_person_sees_only_their_photos_of_them` |
| F139 | REQ-FACE-003 | "not them" is forgotten, so the name passes back | `names_are_shared_but_each_person_sees_only_their_photos_of_them` |
| F140 | REQ-FACE-003 | suggestions offer names with no photo the viewer may see | `names_are_shared_but_each_person_sees_only_their_photos_of_them` |
| F141 | REQ-FACE-003 | a name matches the beginning of a word ("Omas") | `a_name_is_taken_out_of_a_query` |
| F142 | REQ-FACE-002 | a face marked "not them" takes the name again | `people::tests` |
| F143 | REQ-FACE-001 | a face model with an unknown hash is accepted | `face_models_are_all_there_or_none` |
| F144 | REQ-WEB-018 | "this day in every year" takes other days | `days_away_from_home_are_one_trip_named_by_place` |
| F145 | REQ-WEB-018 | a day range takes days outside it | `days_away_from_home_are_one_trip_named_by_place` |
| F146 | REQ-FACE-003 | a name field offers names the viewer has no photo of | `names_are_shared_but_each_person_sees_only_their_photos_of_them` |
| F147 | REQ-FACE-003 | naming joins a person the viewer has no photo of | `names_are_shared_but_each_person_sees_only_their_photos_of_them` |
| F148 | REQ-FACE-003 | renaming joins a person the viewer has no photo of | `names_are_shared_but_each_person_sees_only_their_photos_of_them` |
| F150 | REQ-FACE-002 | a batch runs on past a path that is not UTF-8 | `a_bad_picture_or_a_hang_fails_alone_in_a_batch` |
| F151 | REQ-FIX-001 | search keeps a find marked wrong | `corrections_are_the_houses_and_seen_only_with_ones_photos` |
| F152 | REQ-FIX-001 | a photo the viewer may not see can be corrected | `corrections_are_the_houses_and_seen_only_with_ones_photos` |
| F153 | REQ-FIX-001 | the corrections page lists others' photos | `corrections_are_the_houses_and_seen_only_with_ones_photos` |
| F154 | REQ-FIX-001 | a kind never in the house is still found | `corrections_are_the_houses_and_seen_only_with_ones_photos` |
| F155 | REQ-FIX-001 | wrong finds never raise their kind's bar | `corrections_are_the_houses_and_seen_only_with_ones_photos` |
| F156 | REQ-FIX-002 | a corrected line is searched as first read | `corrections_are_the_houses_and_seen_only_with_ones_photos` |
| F157 | REQ-FIX-001 | the download holds others' photos | `corrections_are_the_houses_and_seen_only_with_ones_photos` |
| F158 | REQ-WEB-019 | the later day is the same day | `days_away_from_home_are_one_trip_named_by_place` |
| F159 | REQ-WEB-019 | the date picker is ignored | `days_away_from_home_are_one_trip_named_by_place` |
| F160 | REQ-WEB-020 | the hidden list names files of a granted library | `the_hidden_list_names_only_ones_own_files` |
| F161 | REQ-WEB-020 | "by name" sorts by date | `the_hidden_list_sorts_narrows_and_shows_several_again` |
| F162 | REQ-WEB-020 | the word does not narrow the list | `the_hidden_list_sorts_narrows_and_shows_several_again` |
| F163 | REQ-WEB-021 | a series keeps its newest shot first | `the_best_shot_leads_its_series` |
| F164 | REQ-WEB-021 | a favourite does not lead its series | `the_best_shot_leads_its_series` |
| F165 | REQ-WEB-021 | the blurriest shot counts as best | `the_best_shot_leads_its_series` |
| F166 | REQ-MAP-002 | the clusters ignore the days | `a_time_range_or_a_trip_narrows_the_map` |
| F167 | REQ-MAP-002 | a backward range is taken | `a_time_range_or_a_trip_narrows_the_map` |
| F168 | REQ-MAP-002 | the page counts and fits every day | `a_time_range_or_a_trip_narrows_the_map` |
| F169 | REQ-MAP-003 | a country keeps every picture | `the_countries_page_and_the_map_of_one_country` |
| F170 | REQ-MAP-003 | any country code is taken | `the_countries_page_and_the_map_of_one_country` |
| F171 | REQ-MAP-003 | a country counts its pictures twice | `the_countries_page_and_the_map_of_one_country` |
| F172 | REQ-WEB-009 | a later step shows as done while an earlier one runs | `the_status_page_shows_the_steps_and_what_waits` |
| F173 | REQ-WEB-009 | the People page does not say faces wait for the look pass | `the_status_page_shows_the_steps_and_what_waits` |
| F174 | REQ-WEB-022 | the video carries no captions track | `a_video_plays_with_its_transcript_as_captions` |
| F175 | REQ-WEB-022 | cues get the wrong end | `a_video_plays_with_its_transcript_as_captions` |
| F176 | REQ-WEB-025 | slow answers are not named | `answers_are_timed_by_route` |
| F177 | REQ-WEB-025 | answers are not recorded | `answers_are_timed_by_route` |
| F178 | REQ-WEB-026 | the chosen pictures are ignored | `a_slideshow_of_the_chosen_pictures` |
| F179 | REQ-MAP-003 | the map shades the wrong countries | `the_countries_page_and_the_map_of_one_country` |
| F180 | REQ-FACE-004 | relations to people the viewer does not know are shown | `relations_between_people_are_seen_only_between_known_people` |
| F181 | REQ-FACE-004 | a name taken off keeps its relations | `relations_between_people_are_seen_only_between_known_people` |
| F184 | REQ-NAV-002 | the apps in the switcher lose their marks | `nav_switcher_is_in_every_page_header` |
| F185 | REQ-STORY-001 | a sign's words never reach the story | `a_story_of_some_days_tells_what_was_seen_and_who_was_there` |
| F186 | REQ-STORY-001 | one person acts in the plural, several in the singular | `story::tests` |
| F187 | REQ-STORY-002 | haiku lines are taken whatever their syllables | `story::tests` |
| F188 | REQ-WEB-027 | a video no longer offers AirPlay | `a_slideshow_of_the_chosen_pictures` |
| F189 | REQ-FIX-003 | the same word in other letters becomes a second own kind | `a_thing_can_be_named_with_the_houses_own_word` |
| F190 | REQ-FIX-003 | a word the detector does not know is refused | `a_thing_can_be_named_with_the_houses_own_word` |
| F191 | REQ-FIX-003 | own words are not offered again | `a_thing_can_be_named_with_the_houses_own_word` |
| F192 | REQ-FIX-003 | on a phone the open sheet covers the photo | `the_viewer_script_moves_every_panel_below_and_saves_in_place` |
| F193 | REQ-FIX-003 | own words typed in a library the viewer may not see are offered | `a_thing_can_be_named_with_the_houses_own_word` |
| F194 | REQ-FIX-003 | own kinds no correction uses are never given out again | `a_thing_can_be_named_with_the_houses_own_word` |
| F195 | REQ-FIX-003 | a correction to an own word is not saved with its kind | `a_thing_can_be_named_with_the_houses_own_word` |
| F196 | REQ-SCAN-006 | serve scans at start although LICHTBILD_SCAN_AT_START=0 | `serve_can_skip_the_scan_at_start` |
| F197 | REQ-SCAN-006 | any value of LICHTBILD_SCAN_AT_START is taken as 1 | `scan_at_start_takes_only_0_or_1` |
| F198 | REQ-WEB-028 | a refusal reached by a link stays a bare text | `refusals_and_empty_answers_say_what_to_do_next` |
| F199 | REQ-WEB-015 | Escape leaves the photo with a panel open | `refusals_and_empty_answers_say_what_to_do_next` |
| F200 | REQ-WEB-028 | the relations form is offered when no one else is named | `relations_between_people_are_seen_only_between_known_people` |
| F201 | REQ-WEB-028 | a search without results gives no hint | `refusals_and_empty_answers_say_what_to_do_next` |
| F202 | REQ-WEB-028 | /days/{who} without days is refused | `refusals_and_empty_answers_say_what_to_do_next` |
| F203 | REQ-MEDIA-005 | a Live Photo's clip stays in the timeline | `a_live_photo_is_one_item_with_its_clip` |
| F204 | REQ-MEDIA-005 | a long video is taken for a Live Photo's clip | `live::tests` |
| F205 | REQ-FACE-006 | People says "No faces yet" while faces are loading | `the_pass_groups_people_and_a_name_finds_them` |
| F206 | REQ-WEB-029 | Recently added lists the oldest files first | `recently_added_shows_the_newest_files_first` |
| F207 | REQ-FACE-007 | the birthday section shows on the wrong days | `the_pass_groups_people_and_a_name_finds_them` |
| F208 | REQ-FACE-007 | a birthday in the future is taken | `birthdays_are_real_dates` |
| F209 | REQ-WEB-030 | blurry photos are not offered for review | `blurry_and_dark_photos_are_offered_for_review` |
| F210 | REQ-WEB-030 | favourites are listed on the review page | `blurry_and_dark_photos_are_offered_for_review` |
| F211 | REQ-TRIP-002 | a pause of hours does not end an event | `events::tests` |
| F212 | REQ-TRIP-002 | dates guessed from file times make events | `events::tests` |
| F213 | REQ-TRIP-002 | a trip's days do not show its events | `many_pictures_close_together_are_an_event` |
| F214 | REQ-FACE-008 | a relation already said is offered again | `the_family_tree_follows_from_relations_and_offers_the_rest` |
| F215 | REQ-FACE-008 | someone else's face is taken for a person's portrait | `the_family_tree_follows_from_relations_and_offers_the_rest` |
| F216 | REQ-FACE-008 | parents are drawn below their children | `relations::tests` |
| F217 | REQ-FACE-008 | a suggestion goes through someone the viewer does not know | `relations::tests` |
| F218 | REQ-TRIP-002 | one library's days show another library's events | `many_pictures_close_together_are_an_event` |
| F219 | REQ-MEDIA-005 | a rescan with a Live Photo does not reconcile | `a_live_photo_is_one_item_with_its_clip` |
| F220 | REQ-AUTH-004 | the browser's cookie opens the API | `the_app_signs_in_and_sees_what_the_person_sees` |
| F221 | REQ-AUTH-004 | an app token stands in for the same-site check on a change | `the_app_signs_in_and_sees_what_the_person_sees` |
| F222 | REQ-AUTH-004 | an ID token issued to the web client signs the app in | `an_app_login_for_a_stranger_or_another_client_gets_no_token` |
| F223 | REQ-API-001 | the API marks a favourite in a library the person may not see | `the_app_signs_in_and_sees_what_the_person_sees` |
| F224 | REQ-API-001 | the API shows an item from a library the person may not see | `the_app_signs_in_and_sees_what_the_person_sees` |
| F225 | REQ-NET-001 | the announcement names the wrong API version | `mdns::` |
| F226 | REQ-AUTH-004 | an app token works as the browser's session, and the other way round | `an_app_token_is_no_browser_session_and_a_browser_session_no_app_token` |
| F227 | REQ-AUTH-004 | after a restart, a stored app token works as a browser session | `an_app_token_is_no_browser_session_and_a_browser_session_no_app_token` |
| F228 | REQ-AUTH-004 | the app nonce leaves out the server address, so a code relayed through a spoofed announcement signs in | `the_app_signs_in_and_sees_what_the_person_sees` |
| F229 | REQ-API-001 | the app hides an item of a library the person may not see | `the_app_hides_favours_and_keeps_albums_for_the_person` |
| F230 | REQ-API-001 | the app puts an item of another library into an album | `the_app_hides_favours_and_keeps_albums_for_the_person` |
| F231 | REQ-API-001 | a bulk hide or favourite through the app reaches another library's items | `the_app_hides_favours_and_keeps_albums_for_the_person` |
| F232 | REQ-API-001 | the app's days query accepts any range, including none | `the_app_gets_the_memories_and_days_the_person_sees` |
| F233 | REQ-API-001 | the app changes or deletes someone else's album | `the_app_hides_favours_and_keeps_albums_for_the_person` |
| F234 | REQ-TRIP-001 | a trip far from every known town is named by its grid key | `a_trip_where_no_town_is_known_has_no_place_name` |
| F235 | REQ-FACE-002 | the face links keep the room of every look-alike, not of the 24 kept | `links_take_no_more_room_than_the_links_kept` |
| F182 | REQ-FACE-005 | hidden faces are still listed with the photo | `strangers_and_people_can_be_hidden_and_shown_again` |
| F183 | REQ-FACE-005 | a hidden person is still suggested by name | `strangers_and_people_can_be_hidden_and_shown_again` |
| F106 | REQ-SEE-001 | a whole-picture texture is kept as a thing | `whole_picture_boxes_need_a_sure_find` |
| F105 | REQ-SEE-002 | search by meaning returns every picture, matching or not | `what_was_seen_is_stored_searched_and_shown` |
| F27 | REQ-PLACE-001 | GeoNames lines are split on `\n` only, leaving `\r` from CRLF files | `crlf_line_endings` |

Not covered by a planted fault yet: REQ-IDX-001 (schema migration), REQ-CFG-001
(error messages), REQ-REL-001 (checked by the release workflow itself at the
first tag).

The page checks a suggestion's people again (src/web.rs, person_page);
with both checks in place, planting either alone cannot show a hidden
name, so F217 plants into suggest() and its unit test catches it.

Retired: F75 (a stored session survives the person's removal from the
configuration). Since the stored session is also bound to the identity the
person signed in with (F77), planting F75 alone cannot succeed: two checks
guard the property, and F77 plants into the one that is left.

