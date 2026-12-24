(ns frontend.handler.productivity-test
  (:require [cljs.test :refer [deftest is testing]]
            [frontend.handler.productivity :as prod]))

;; Wednesday 2026-12-23 10:00 local time
(def now (js/Date. 2026 11 23 10 0))

(defn- ms [y m d h mi] (.getTime (js/Date. y (dec m) d h mi)))

(deftest parse-quick-add-vietnamese-day-words-test
  (is (= "Gửi báo giá" (:title (prod/parse-quick-add "Gửi báo giá hôm nay" now))))
  (is (= (ms 2026 12 23 0 0) (:deadline (prod/parse-quick-add "Gửi báo giá hôm nay" now))))
  (is (= "Họp" (:title (prod/parse-quick-add "Họp ngày mai 9h" now)))))

(deftest parse-quick-add-test
  (testing "relative day, time, priority and project"
    (is (= {:title "Gọi khách" :deadline (ms 2026 12 24 9 0)
            :priority :logseq.property/priority.high :projects ["Dự án A"]}
           (prod/parse-quick-add "Gọi khách mai 9h !cao #[[Dự án A]]" now))))
  (testing "simple tag project and date"
    (is (= {:title "Viết báo cáo" :deadline (ms 2026 12 25 14 30)
            :priority nil :projects ["work"]}
           (prod/parse-quick-add "Viết báo cáo 25/12 14:30 #work" now))))
  (testing "weekday goes to the next occurrence"
    (is (= (ms 2026 12 28 0 0) (:deadline (prod/parse-quick-add "Họp t2" now)))))
  (testing "time only means today"
    (is (= (ms 2026 12 23 17 0) (:deadline (prod/parse-quick-add "Gửi mail 5pm" now)))))
  (testing "plain text"
    (is (= {:title "Đọc sách" :deadline nil :priority nil :projects []}
           (prod/parse-quick-add "Đọc sách" now)))))

(defn- task [id status deadline & [refs]]
  {:db/id id :logseq.property/status {:db/ident status}
   :logseq.property/deadline deadline :block/refs refs})

(deftest today-buckets-test
  (let [tasks [(task 1 :logseq.property/status.todo (ms 2026 12 20 9 0))
               (task 2 :logseq.property/status.todo (ms 2026 12 23 18 0))
               (task 3 :logseq.property/status.doing nil)
               (task 4 :logseq.property/status.done (ms 2026 12 20 9 0))
               (task 5 :logseq.property/status.todo (ms 2026 12 30 9 0))]
        {:keys [overdue today doing]} (prod/today-buckets tasks now)]
    (is (= [1] (map :db/id overdue)))
    (is (= [2] (map :db/id today)))
    (is (= [3] (map :db/id doing)))))

(deftest project-stats-test
  (let [p {:db/id 10 :block/name "a" :block/title "A"}
        stats (prod/project-stats [(task 1 :logseq.property/status.done nil [p])
                                   (task 2 :logseq.property/status.todo nil [p])
                                   (task 3 :logseq.property/status.canceled nil [p])])]
    (is (= [{:total 2 :done 1 :percent 50}]
           (map #(select-keys % [:total :done :percent]) stats)))))

(deftest habit-grid-test
  (is (= {1 #{20261222 20261223}}
         (prod/habit-grid [{:block-id 1 :created-at (ms 2026 12 22 8 0)}
                           {:block-id 1 :created-at (ms 2026 12 23 8 0)}]))))
