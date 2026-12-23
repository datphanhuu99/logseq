(ns frontend.components.template-library
  "Library of ready-made page templates with preview, plus templates saved
  from existing pages (stored locally in localStorage)."
  (:require [clojure.string :as string]
            [frontend.context.i18n :refer [t]]
            [frontend.handler.export.text :as export-text]
            [frontend.handler.notification :as notification]
            [frontend.rfx :as rfx]
            [frontend.state :as state]
            [frontend.storage :as storage]
            [frontend.ui :as ui]
            [io.factorhouse.hsx.core :as hsx]
            [logseq.shui.hooks :as hooks]
            [logseq.shui.ui :as shui]
            [promesa.core :as p]))

(def storage-key :ls-user-templates)

(def built-in-templates
  "Markdown bodies, `- ` bullets become blocks when inserted."
  {:weekly-report
   {:vi "- # Báo cáo tuần\n- **Tuần:** \n- ## Kết quả chính\n\t- \n- ## Đang làm\n\t- \n- ## Vướng mắc\n\t- \n- ## Kế hoạch tuần tới\n\t- "
    :en "- # Weekly report\n- **Week:** \n- ## Highlights\n\t- \n- ## In progress\n\t- \n- ## Blockers\n\t- \n- ## Next week\n\t- "}
   :monthly-report
   {:vi "- # Báo cáo tháng\n- **Tháng:** \n- ## Tổng quan\n\t- \n- ## Chỉ số\n\t- | Chỉ số | Mục tiêu | Thực tế |\n\t  |---|---|---|\n\t  |  |  |  |\n- ## Thành tựu\n\t- \n- ## Bài học\n\t- \n- ## Mục tiêu tháng sau\n\t- "
    :en "- # Monthly report\n- **Month:** \n- ## Overview\n\t- \n- ## Metrics\n\t- | Metric | Target | Actual |\n\t  |---|---|---|\n\t  |  |  |  |\n- ## Wins\n\t- \n- ## Lessons\n\t- \n- ## Goals for next month\n\t- "}
   :meeting-notes
   {:vi "- # Biên bản họp\n- **Thời gian:** \n- **Thành phần:** \n- ## Nội dung\n\t- \n- ## Quyết định\n\t- \n- ## Việc cần làm\n\t- TODO \n- > [!note] Ghi chú\n  > "
    :en "- # Meeting notes\n- **Date:** \n- **Attendees:** \n- ## Agenda\n\t- \n- ## Decisions\n\t- \n- ## Action items\n\t- TODO \n- > [!note] Notes\n  > "}
   :project-proposal
   {:vi "- # Đề xuất dự án\n- ## Bối cảnh\n\t- \n- ## Mục tiêu\n\t- \n- ## Phạm vi\n\t- \n- ## Kế hoạch & mốc thời gian\n\t- \n- ## Nguồn lực & chi phí\n\t- \n- ## Rủi ro\n\t- > [!warning] Rủi ro chính\n\t  > "
    :en "- # Project proposal\n- ## Background\n\t- \n- ## Goals\n\t- \n- ## Scope\n\t- \n- ## Plan & milestones\n\t- \n- ## Resources & budget\n\t- \n- ## Risks\n\t- > [!warning] Key risks\n\t  > "}
   :journal
   {:vi "- # Nhật ký\n- ## Hôm nay biết ơn\n\t- \n- ## Điều đã làm\n\t- \n- ## Cảm nhận\n\t- \n- ## Ngày mai\n\t- "
    :en "- # Journal\n- ## Grateful for\n\t- \n- ## What I did\n\t- \n- ## How I feel\n\t- \n- ## Tomorrow\n\t- "}
   :cv
   {:vi "- # Họ và tên\n- Email · Điện thoại · Thành phố\n- ## Giới thiệu\n\t- \n- ## Kinh nghiệm\n\t- ### Vị trí — Công ty (năm – năm)\n\t\t- \n- ## Học vấn\n\t- \n- ## Kỹ năng\n\t- "
    :en "- # Full name\n- Email · Phone · City\n- ## Summary\n\t- \n- ## Experience\n\t- ### Role — Company (year – year)\n\t\t- \n- ## Education\n\t- \n- ## Skills\n\t- "}
   :reading-notes
   {:vi "- # Ghi chú đọc sách\n- **Sách:** \n- **Tác giả:** \n- ## Tóm tắt\n\t- \n- ## Ý chính\n\t- \n- ## Trích dẫn\n\t- > \n- ## Áp dụng\n\t- "
    :en "- # Reading notes\n- **Book:** \n- **Author:** \n- ## Summary\n\t- \n- ## Key ideas\n\t- \n- ## Quotes\n\t- > \n- ## How to apply\n\t- "}})

(def ^:private title-keys
  {:weekly-report {:title-key :template-library/weekly-report}
   :monthly-report {:title-key :template-library/monthly-report}
   :meeting-notes {:title-key :template-library/meeting-notes}
   :project-proposal {:title-key :template-library/project-proposal}
   :journal {:title-key :template-library/journal}
   :cv {:title-key :template-library/cv}
   :reading-notes {:title-key :template-library/reading-notes}})

(defn- locale-key
  []
  (if (string/starts-with? (str (:preferred-language (rfx/snapshot))) "vi") :vi :en))

(defonce *user-templates (atom (vec (storage/get storage-key))))

(defn- persist-user-templates!
  [templates]
  (reset! *user-templates (vec templates))
  (storage/set storage-key (vec templates)))

(defn save-page-as-template!
  [page]
  (p/let [md (export-text/export-blocks-as-markdown (state/get-current-repo) (:block/uuid page)
                                                     {:indent-style "dashes"
                                                      :remove-options #{:property}
                                                      :other-options {}})]
    (when-not (string/blank? md)
      (persist-user-templates!
       (conj (vec (remove #(= (:name %) (:block/title page)) @*user-templates))
             {:name (:block/title page) :md md}))
      (notification/show! (t :template-library/saved (:block/title page)) :success))))

(defn- preview
  [md]
  [:pre.ls-template-preview md])

(hsx/defc picker
  "on-pick receives the markdown text of the chosen template."
  [on-pick]
  (let [user-templates (hooks/use-atom-value *user-templates)
        lang (locale-key)
        items (concat
               (for [[k bodies] built-in-templates]
                 {:id (str "built-in-" (name k))
                  :title (t (get-in title-keys [k :title-key]))
                  :md (get bodies lang)})
               (for [{:keys [name md]} user-templates]
                 {:id (str "user-" name) :title name :md md :user? true}))
        [selected set-selected!] (hooks/use-state (:id (first items)))
        current (or (some #(when (= selected (:id %)) %) items) (first items))]
    [:div.ls-template-library
     [:h2.text-lg.font-medium.mb-3 (t :template-library/title)]
     [:div.flex.gap-4
      [:ul.ls-template-list
       (for [{:keys [id title user?]} items]
         [:li {:key id
               :class (when (= id (:id current)) "active")
               :on-click #(set-selected! id)
               :on-double-click #(on-pick (:md current))}
          [:span title]
          (when user?
            [:a.opacity-50.hover:opacity-100
             {:title (t :template-library/delete)
              :on-click (fn [e]
                          (.stopPropagation e)
                          (persist-user-templates! (remove #(= (str "user-" (:name %)) id) user-templates)))}
             (ui/icon "x" {:size 14})])])]
      [:div.flex-1.flex.flex-col.gap-3
       (when current (preview (:md current)))
       [:div.flex.justify-end
        (shui/button {:size :sm
                      :disabled (nil? current)
                      :on-click #(on-pick (:md current))}
                     (t :template-library/insert))]]]]))
