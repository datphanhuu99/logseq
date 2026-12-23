(ns frontend.components.callout-test
  (:require [cljs.test :refer [deftest is testing]]
            [frontend.components.callout :as callout]))

(deftest parse-callout
  (testing "title and body"
    (is (= {:type "warning"
            :fold nil
            :title [["Plain" "Careful"]]
            :body [["Paragraph" [["Plain" "body"]]]]}
           (callout/parse [["Paragraph" [["Plain" "[!WARNING] Careful"] ["Break_Line"] ["Plain" "body"]]]]))))
  (testing "foldable without title"
    (is (= {:type "note" :fold "-" :title [] :body [["Paragraph" [["Plain" "x"]]]]}
           (callout/parse [["Paragraph" [["Plain" "[!note]-"]]] ["Paragraph" [["Plain" "x"]]]]))))
  (testing "plain quote is not a callout"
    (is (nil? (callout/parse [["Paragraph" [["Plain" "just a quote"]]]])))))

(deftest callout-kind
  (is (= "danger" (callout/kind "Error")))
  (is (= "note" (callout/kind "unknown")))
  (is (= "tip" (callout/kind "tip"))))
